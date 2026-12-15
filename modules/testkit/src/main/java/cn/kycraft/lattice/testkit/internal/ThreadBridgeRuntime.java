package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.CrossThreadWaitRejected;
import cn.kycraft.lattice.testkit.TargetThreadUnavailable;
import cn.kycraft.lattice.testkit.TestTimeout;
import cn.kycraft.lattice.testkit.TickAction;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Process-wide transport used only by the frozen public ThreadBridge facade. */
public final class ThreadBridgeRuntime {
    public enum Target { CLIENT, SERVER }

    public interface Dispatcher {
        boolean isTargetThread(Target target);
        Target currentTarget();
        long tick(Target target);
        long heartbeatNanos(Target target);
        <T> CompletableFuture<T> submit(Target target, Callable<T> action, long deadlineTick);
        CompletableFuture<Void> submitTicks(Target target, int ticks, TickAction action, long deadlineTick);
        boolean isClosing();
        default boolean acceptsSubmissions() { return !isClosing(); }
        default void onWaitCancelled(Target target) { }
    }

    @FunctionalInterface
    public interface StepObserver { void firstTargetTick(long tick); }

    private static final AtomicReference<Dispatcher> DISPATCHER = new AtomicReference<>();
    private static final ScheduledExecutorService MONITOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "lattice-testkit-bridge-monitor"); t.setDaemon(true); return t;
    });
    private static final ThreadLocal<Target> EXECUTING = new ThreadLocal<>();
    private static final ThreadLocal<StepObserver> STEP_OBSERVER = new ThreadLocal<>();
    private ThreadBridgeRuntime() {}

    public static void install(Dispatcher dispatcher) {
        Objects.requireNonNull(dispatcher, "dispatcher");
        Dispatcher prior = DISPATCHER.get();
        if (prior != null && prior != dispatcher) throw new IllegalStateException("A testkit bridge is already installed");
        DISPATCHER.compareAndSet(null, dispatcher);
    }

    public static void uninstall(Dispatcher dispatcher) { DISPATCHER.compareAndSet(dispatcher, null); }
    public static Target enter(Target target) { Target before = EXECUTING.get(); EXECUTING.set(target); return before; }
    public static void leave(Target before) { if (before == null) EXECUTING.remove(); else EXECUTING.set(before); }
    public static long currentTick(Target target) { return requireDispatcher().tick(target); }
    public static boolean installed() { return DISPATCHER.get() != null; }
    public static void beginStep(StepObserver observer) { STEP_OBSERVER.set(Objects.requireNonNull(observer)); }
    public static void endStep() { STEP_OBSERVER.remove(); }

    public static <T> T call(Target target, Callable<T> action, int timeoutTicks) throws Exception {
        Objects.requireNonNull(action, "action"); requireTicks(timeoutTicks);
        Dispatcher dispatcher = requireDispatcher(); ensureAccepting(dispatcher);
        Target current = activeTarget(dispatcher);
        StepObserver observer = STEP_OBSERVER.get();
        if (current == target || dispatcher.isTargetThread(target)) {
            observeFirstTargetTick(observer, dispatcher, target);
            return action.call();
        }
        rejectCrossWait(current, target);
        long startTick = dispatcher.tick(target);
        long deadlineTick = saturatingAdd(startTick, timeoutTicks);
        CompletableFuture<T> future = dispatcher.submit(target, () -> {
            observeFirstTargetTick(observer, dispatcher, target);
            return action.call();
        }, deadlineTick);
        return await(dispatcher, target, future, timeoutNanos(timeoutTicks));
    }

    public static void ticks(Target target, int ticks, TickAction action) throws Exception {
        Objects.requireNonNull(action, "action"); requireTicks(ticks);
        Dispatcher dispatcher = requireDispatcher(); ensureAccepting(dispatcher);
        Target current = activeTarget(dispatcher);
        if (current == target || dispatcher.isTargetThread(target))
            throw new CrossThreadWaitRejected("A target thread cannot synchronously wait for future " + target + " ticks");
        rejectCrossWait(current, target);
        long startTick = dispatcher.tick(target);
        StepObserver observer = STEP_OBSERVER.get();
        AtomicBoolean firstTick = new AtomicBoolean(true);
        CompletableFuture<Void> future = dispatcher.submitTicks(target, ticks, () -> {
            if (firstTick.compareAndSet(true, false)) observeFirstTargetTick(observer, dispatcher, target);
            action.run();
        }, saturatingAdd(startTick, ticks));
        await(dispatcher, target, future, timeoutNanos(ticks));
    }

    private static Target activeTarget(Dispatcher dispatcher) {
        Target local = EXECUTING.get();
        return local != null ? local : dispatcher.currentTarget();
    }
    private static void rejectCrossWait(Target current, Target requested) {
        if (current != null && current != requested) throw new CrossThreadWaitRejected(
                "Synchronous wait from " + current + " to " + requested + " is rejected to prevent client/server deadlock");
    }
    private static void observeFirstTargetTick(StepObserver observer, Dispatcher dispatcher, Target target) {
        if (observer != null) observer.firstTargetTick(dispatcher.tick(Target.SERVER));
    }
    private static <T> T await(Dispatcher dispatcher, Target target, CompletableFuture<T> future, long timeoutNanos) throws Exception {
        long wallDeadline = System.nanoTime() + timeoutNanos;
        AtomicReference<Boolean> cancellationNotified = new AtomicReference<>(false);
        var monitor = MONITOR.scheduleAtFixedRate(() -> {
            if (future.isDone()) return;
            if (dispatcher.isClosing()) {
                if (future.completeExceptionally(new TargetThreadUnavailable("Test host is closed"))) notifyCancelled(dispatcher, target, cancellationNotified);
            } else if (System.nanoTime() - dispatcher.heartbeatNanos(target) >= TimeUnit.SECONDS.toNanos(2)) {
                if (future.completeExceptionally(new TargetThreadUnavailable(target + " heartbeat did not advance for 2 seconds"))) notifyCancelled(dispatcher, target, cancellationNotified);
            } else if (System.nanoTime() >= wallDeadline) {
                if (future.completeExceptionally(new TestTimeout(target + " callback exceeded its wall-clock budget"))) notifyCancelled(dispatcher, target, cancellationNotified);
            }
        }, 50, 50, TimeUnit.MILLISECONDS);
        try {
            return future.get(timeoutNanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            notifyCancelled(dispatcher, target, cancellationNotified);
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (TimeoutException timeout) {
            if (future.completeExceptionally(new TestTimeout(target + " callback exceeded its wall-clock budget"))) notifyCancelled(dispatcher, target, cancellationNotified);
            return unwrap(future);
        } catch (ExecutionException failure) {
            return throwCause(failure.getCause());
        } finally { monitor.cancel(false); }
    }
    private static void notifyCancelled(Dispatcher dispatcher, Target target, AtomicReference<Boolean> notified) {
        if (notified.compareAndSet(false, true)) dispatcher.onWaitCancelled(target);
    }
    private static <T> T unwrap(CompletableFuture<T> future) throws Exception {
        try { return future.get(); } catch (ExecutionException failure) { return throwCause(failure.getCause()); }
    }
    @SuppressWarnings("unchecked") private static <T> T throwCause(Throwable cause) throws Exception {
        if (cause instanceof Exception exception) throw exception;
        if (cause instanceof Error error) throw error;
        throw new RuntimeException(cause);
    }
    private static Dispatcher requireDispatcher() {
        Dispatcher dispatcher = DISPATCHER.get();
        if (dispatcher == null) throw new TargetThreadUnavailable("Minecraft test host is not ready");
        return dispatcher;
    }
    private static void ensureAccepting(Dispatcher dispatcher) { if (!dispatcher.acceptsSubmissions()) throw new TargetThreadUnavailable("Minecraft test host is closing"); }
    private static void requireTicks(int ticks) { if (ticks <= 0) throw new IllegalArgumentException("timeoutTicks must be positive"); }
    private static long timeoutNanos(int ticks) { return TimeUnit.MILLISECONDS.toNanos(Math.max(5000L, (long) ticks * 250L)); }
    private static long saturatingAdd(long left, long right) { return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right; }
}
