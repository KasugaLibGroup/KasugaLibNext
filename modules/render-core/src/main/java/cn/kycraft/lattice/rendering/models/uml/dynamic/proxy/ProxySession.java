package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControllerBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ManagedAnimationScope;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ScopeAdvance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ScopeAdvanceCause;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ScopeAdvanceResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetBinding;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Per-element owner of one logical scope and one declared composition.
 *
 * <p>The session never creates a second clock. Every successful tick observes input, prepares the
 * controller, advances this scope once and writes back only after the step commits. Frame inputs
 * are routed to the visual port and cannot alter revision.
 *
 * <p>Lifecycle, tick and frame operations are serialized. A tick either commits before writeback
 * or returns its failure through {@link ProxyTickOutcome}; a post-commit visual failure is
 * reported as both {@code advanced} and {@code aborted}. Rebind only rebuilds while the session is
 * waiting for a resource, so repeated calls after recovery are idempotent.
 *
 * @param <T> host element type
 * @param <I> observed input type
 * @param <O> committed output type
 * @param <C> queued command type
 * @param <F> visual frame input type
 */
public final class ProxySession<T, I, O, C, F> implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(ProxySession.class);

    private final ProxyAttachToken token;
    private final ProxyKey<T> key;
    private final T element;
    private final ProxyComposition<T, I, O, C, F> composition;
    private final ManagedAnimationScope scope;
    private final Consumer<ProxySession<?, ?, ?, ?, ?>> closeCallback;
    private final ArrayDeque<C> commands = new ArrayDeque<>();

    private ProxyLifecycleState state = ProxyLifecycleState.NEW;
    private Long lastGameTime;
    private boolean resumeAfterRecovery;

    ProxySession(
            ProxyAttachToken token,
            ProxyKey<T> key,
            T element,
            ProxyComposition<T, I, O, C, F> composition,
            Consumer<ProxySession<?, ?, ?, ?, ?>> closeCallback
    ) {
        this.token = Objects.requireNonNull(token, "token");
        this.key = Objects.requireNonNull(key, "key");
        this.element = Objects.requireNonNull(element, "element");
        this.composition = Objects.requireNonNull(composition, "composition");
        this.closeCallback = Objects.requireNonNull(closeCallback, "closeCallback");

        ManagedAnimationScope.Builder builder = ManagedAnimationScope.builder(
                        UUID.randomUUID(), composition.policy())
                .controller(ControllerBinding.create(composition.controllerPort().controller()));
        for (ProxyPlaybackRoot root : composition.playbackRoots()) {
            builder.rootPlayback(root.definitionId(), root.binding(), root.events());
        }
        if (composition.playbackCommandApplierFactory() != null) {
            builder.commandApplierFactory(composition.playbackCommandApplierFactory());
        }
        for (TargetBinding<?> target : composition.targets()) {
            builder.target(target);
        }
        ManagedAnimationScope built = builder.build();
        try {
            composition.visualPort().bind(built.renderPort());
            this.scope = built;
        } catch (RuntimeException | Error failure) {
            try {
                built.close();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            try {
                composition.visualPort().close();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Returns the token reserved for this attachment.
     * @return attachment token, unchanged across visual rebinds
     */
    public ProxyAttachToken token() {
        return token;
    }

    /**
     * Returns the registered definition key.
     * @return typed key, unchanged across visual rebinds
     */
    public ProxyKey<T> key() {
        return key;
    }

    /**
     * Reads the current lifecycle state.
     * @return lifecycle state when read
     */
    public synchronized ProxyLifecycleState state() {
        return state;
    }

    /**
     * Reads the revision of the logical scope, not a render frame counter.
     * @return current scope revision
     */
    public synchronized long revision() {
        return scope.currentRevision();
    }

    /**
     * Reports whether this session has reached its terminal state.
     * @return true after closure starts, even if cleanup fails
     */
    public synchronized boolean isClosed() {
        return state == ProxyLifecycleState.CLOSED;
    }

    /**
     * Starts the session or attempts recovery if resources are missing. Does not resume a suspended session.
     * @return true if the session is active on return
     */
    public synchronized boolean activate() {
        if (state == ProxyLifecycleState.CLOSED || state == ProxyLifecycleState.ACTIVE) {
            return state == ProxyLifecycleState.ACTIVE;
        }
        if (state == ProxyLifecycleState.SUSPENDED) {
            return false;
        }
        if (state == ProxyLifecycleState.RESOURCE_WAIT) {
            return recoverVisual() && state == ProxyLifecycleState.ACTIVE;
        }
        return startVisual();
    }

    /**
     * Submits an observed game tick. Commands precede observation, and writeback follows scope advancement.
     * An inactive session or a repeated processed game time can return without advancing. A committed step
     * may still report a failure, and retrying that same game time does not replay the committed step.
     * @param gameTime host game-time value used for duplicate suppression, not as a step duration
     * @param deltaSeconds elapsed time submitted to the scope's step policy
     * @return lifecycle, advancement, revision and any reported failure
     */
    public synchronized ProxyTickOutcome tick(long gameTime, double deltaSeconds) {
        if (!ensureActive()) {
            return outcome(false, false, null);
        }
        if (lastGameTime != null && lastGameTime == gameTime) {
            return outcome(false, false, null);
        }
        return advanceObservedStep(gameTime, deltaSeconds);
    }

    private ProxyTickOutcome advanceObservedStep(long gameTime, double deltaSeconds) {
        try {
            drainCommands();
            I input = composition.inputPort().observe(element);
            composition.controllerPort().prepare(input);
        } catch (RuntimeException failure) {
            return outcome(false, true, failure);
        }

        long revisionBeforeAdvance = scope.currentRevision();
        ScopeAdvanceResult result;
        try {
            result = scope.advance(new ScopeAdvance(
                    deltaSeconds, ScopeAdvanceCause.GAME_TICK));
        } catch (RuntimeException failure) {
            boolean advanced = scope.currentRevision() != revisionBeforeAdvance;
            if (advanced) {
                lastGameTime = gameTime;
            }
            return outcome(advanced, true, failure);
        }
        boolean advanced = !result.steps().isEmpty();
        if (advanced) {
            lastGameTime = gameTime;
        }
        if (result.aborted()) {
            return outcome(advanced, true, result.failure());
        }
        lastGameTime = gameTime;
        return publishCommittedStep(advanced);
    }

    private ProxyTickOutcome publishCommittedStep(boolean advanced) {
        RuntimeException failure = null;
        try {
            composition.visualPort().tick(element);
        } catch (RuntimeException visualFailure) {
            failure = visualFailure;
            LOG.error("Proxy visual maintenance failed for {}", key.id(), visualFailure);
        }

        O output;
        try {
            output = composition.controllerPort().output();
        } catch (RuntimeException outputFailure) {
            return outcome(advanced, true, mergeFailure(failure, outputFailure));
        }
        if (output == null) {
            return outcome(advanced, failure != null, failure);
        }

        ProxyWritebackCheckpoint checkpoint;
        try {
            checkpoint = composition.writebackPort().beginWriteback(element);
        } catch (RuntimeException checkpointFailure) {
            return outcome(advanced, true, mergeFailure(failure, checkpointFailure));
        }
        try {
            composition.writebackPort().writeback(element, output);
            return outcome(advanced, failure != null, failure);
        } catch (RuntimeException writebackFailure) {
            try {
                checkpoint.rollback();
            } catch (RuntimeException rollbackFailure) {
                writebackFailure.addSuppressed(rollbackFailure);
            }
            return outcome(advanced, true, mergeFailure(failure, writebackFailure));
        }
    }

    /**
     * Forwards visual input without advancing the logical scope. Also accepted before the first activation.
     * @param frame frame input forwarded to the visual port
     * @return false if suspended, waiting, closed, or the visual port throws a runtime exception
     */
    public synchronized boolean publishFrame(F frame) {
        if (state == ProxyLifecycleState.CLOSED
                || state == ProxyLifecycleState.SUSPENDED
                || state == ProxyLifecycleState.RESOURCE_WAIT) {
            return false;
        }
        try {
            composition.visualPort().publishFrame(frame);
            return true;
        } catch (RuntimeException failure) {
            LOG.error("Proxy frame publication failed for {}", key.id(), failure);
            return false;
        }
    }

    /**
     * Queues a command in FIFO order for the next observed logical step. A failing command stays at the
     * head of the queue; commands successfully applied before it are not replayed. A closed session ignores commands.
     * @param command non-null command to queue
     * @throws NullPointerException if the command is null, including on a closed session
     */
    public synchronized void submitCommand(C command) {
        Objects.requireNonNull(command, "command");
        if (state == ProxyLifecycleState.CLOSED) {
            return;
        }
        commands.addLast(command);
    }

    /**
     * Quiesces the logical scope and visual subtree without closing them. If awaiting resources,
     * records that a later recovery should leave the session suspended.
     */
    public synchronized void suspend() {
        if (state == ProxyLifecycleState.CLOSED || state == ProxyLifecycleState.SUSPENDED) {
            return;
        }
        if (state == ProxyLifecycleState.RESOURCE_WAIT) {
            resumeAfterRecovery = true;
            return;
        }
        transitionToQuiesced(ProxyLifecycleState.SUSPENDED, false);
    }

    /**
     * Starts or resumes the visual subtree and scope, attempting visual recovery when needed.
     * @return true when active on return, false if closed or unable to resume
     */
    public synchronized boolean resume() {
        if (state == ProxyLifecycleState.CLOSED) {
            return false;
        }
        if (state != ProxyLifecycleState.SUSPENDED) {
            if (state == ProxyLifecycleState.NEW) {
                return activate();
            }
            if (state == ProxyLifecycleState.RESOURCE_WAIT) {
                resumeAfterRecovery = false;
                return recoverVisual();
            }
            return state == ProxyLifecycleState.ACTIVE;
        }
        return startVisual();
    }

    /**
     * Quiesces the session pending visual resources while retaining its logical scope. If already
     * suspended, recovery retains that suspension unless the owner requests a resume.
     */
    public synchronized void waitForResource() {
        if (state == ProxyLifecycleState.CLOSED
                || state == ProxyLifecycleState.RESOURCE_WAIT) {
            return;
        }
        transitionToQuiesced(
                ProxyLifecycleState.RESOURCE_WAIT,
                state == ProxyLifecycleState.SUSPENDED);
    }

    /**
     * Swaps in a fresh visual subtree while preserving this session's logical scope. A failed
     * replacement leaves the session in resource-wait so the owner can retry.
     */
    public synchronized boolean rebind() {
        if (state == ProxyLifecycleState.CLOSED) {
            return false;
        }
        if (state == ProxyLifecycleState.ACTIVE
                || state == ProxyLifecycleState.SUSPENDED) {
            return true;
        }
        if (state != ProxyLifecycleState.RESOURCE_WAIT) {
            return false;
        }
        return recoverVisual();
    }

    synchronized ManagedAnimationScope animationScope() {
        return scope;
    }

    T elementForRuntime() {
        return element;
    }

    /**
     * Closes the scope and visuals, discards queued commands and releases the runtime reservation.
     * Repeated calls do nothing, even when the first call reported a cleanup failure.
     * @throws RuntimeException if a cleanup operation fails
     */
    @Override
    public synchronized void close() {
        if (state == ProxyLifecycleState.CLOSED) {
            return;
        }
        state = ProxyLifecycleState.CLOSED;
        resumeAfterRecovery = false;
        commands.clear();
        RuntimeException failure = null;
        try {
            scope.close();
        } catch (RuntimeException cleanupFailure) {
            failure = cleanupFailure;
        }
        try {
            composition.visualPort().close();
        } catch (RuntimeException cleanupFailure) {
            if (failure == null) {
                failure = cleanupFailure;
            } else {
                failure.addSuppressed(cleanupFailure);
            }
        }
        closeCallback.accept(this);
        if (failure != null) {
            throw failure;
        }
    }

    private void drainCommands() {
        while (!commands.isEmpty()) {
            composition.commandPort().accept(element, commands.peekFirst());
            commands.removeFirst();
        }
    }

    private boolean startVisual() {
        try {
            if (!composition.visualPort().isReady(element)) {
                enterResourceWait(false, null, true);
                return false;
            }
            composition.visualPort().resume();
            scope.resume();
            state = ProxyLifecycleState.ACTIVE;
            resumeAfterRecovery = false;
            return true;
        } catch (RuntimeException failure) {
            enterResourceWait(false, failure, true);
            return false;
        }
    }

    private boolean ensureActive() {
        if (state == ProxyLifecycleState.CLOSED) {
            return false;
        }
        if (state == ProxyLifecycleState.NEW) {
            return activate();
        }
        if (state == ProxyLifecycleState.RESOURCE_WAIT) {
            return recoverVisual() && state == ProxyLifecycleState.ACTIVE;
        }
        try {
            if (!composition.visualPort().isReady(element)) {
                enterResourceWait(false, null, true);
                return false;
            }
        } catch (RuntimeException failure) {
            enterResourceWait(false, failure, true);
            return false;
        }
        return state == ProxyLifecycleState.ACTIVE;
    }

    private boolean recoverVisual() {
        boolean preserveSuspended = resumeAfterRecovery;
        try {
            if (!composition.visualPort().isReady(element)
                    || !composition.visualPort().rebind(element)) {
                suspendAfterFailedRecovery(preserveSuspended, null);
                return false;
            }
            if (!preserveSuspended) {
                composition.visualPort().resume();
                scope.resume();
            }
            state = preserveSuspended
                    ? ProxyLifecycleState.SUSPENDED
                    : ProxyLifecycleState.ACTIVE;
            resumeAfterRecovery = false;
            return true;
        } catch (RuntimeException failure) {
            suspendAfterFailedRecovery(preserveSuspended, failure);
            return false;
        }
    }

    private void suspendAfterFailedRecovery(
            boolean preserveSuspended,
            @Nullable RuntimeException failure
    ) {
        enterResourceWait(preserveSuspended, failure, failure != null);
    }

    private void enterResourceWait(
            boolean preserveSuspended,
            @Nullable RuntimeException failure,
            boolean quiesce
    ) {
        state = ProxyLifecycleState.RESOURCE_WAIT;
        resumeAfterRecovery = preserveSuspended;
        if (failure != null) {
            LOG.error("Proxy visual lifecycle failed for {}", key.id(), failure);
        }
        if (quiesce) {
            quiesceVisual(failure);
        }
    }

    private void transitionToQuiesced(
            ProxyLifecycleState target,
            boolean preserveSuspended
    ) {
        boolean alreadyQuiesced = state == ProxyLifecycleState.SUSPENDED
                || state == ProxyLifecycleState.RESOURCE_WAIT;
        state = target;
        resumeAfterRecovery = preserveSuspended;
        if (!alreadyQuiesced) {
            quiesceVisual(null);
        }
    }

    private void quiesceVisual(@Nullable RuntimeException failure) {
        try {
            scope.pause();
        } catch (RuntimeException pauseFailure) {
            attachFailure(failure, pauseFailure);
        }
        try {
            composition.visualPort().suspend();
        } catch (RuntimeException suspendFailure) {
            attachFailure(failure, suspendFailure);
        }
    }

    private static RuntimeException mergeFailure(
            @Nullable RuntimeException first,
            RuntimeException second
    ) {
        if (first == null) {
            return second;
        }
        attachFailure(first, second);
        return first;
    }

    private static void attachFailure(
            @Nullable RuntimeException primary,
            RuntimeException secondary
    ) {
        if (primary != null && primary != secondary) {
            primary.addSuppressed(secondary);
        }
    }

    private ProxyTickOutcome outcome(boolean advanced, boolean aborted,
                                     @Nullable RuntimeException failure) {
        return new ProxyTickOutcome(
                state, advanced, scope.currentRevision(), aborted, failure);
    }
}
