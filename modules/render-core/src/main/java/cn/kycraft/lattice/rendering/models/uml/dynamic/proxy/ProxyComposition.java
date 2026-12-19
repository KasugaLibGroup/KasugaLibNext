package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.LogicalStepPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackCommandApplierFactory;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetBinding;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * One indivisible machine/model/parts composition for an element. All ports are declared together
 * so a session cannot choose a machine and visual from unrelated owners.
 * @param <T> host element type
 * @param <I> observed input type
 * @param <O> committed output type
 * @param <C> host command type
 * @param <F> visual frame input type
 * @param policy logical step policy for the session's scope
 * @param inputPort reads the host after queued commands
 * @param controllerPort prepares input and exposes committed output
 * @param writebackPort applies non-null output to the host after advancement
 * @param commandPort handles queued host commands before observation
 * @param visualPort owns visual binding, maintenance and frame input
 * @param targets logical target bindings, copied in iteration order
 * @param playbackRoots playback root definitions installed when constructing the scope; copied
 * @param playbackCommandApplierFactory custom playback command applier factory, or null to use the scope default
 */
public record ProxyComposition<T, I, O, C, F>(
        LogicalStepPolicy policy,
        ProxyInputPort<T, I> inputPort,
        ProxyControllerPort<I, O> controllerPort,
        ProxyWritebackPort<T, O> writebackPort,
        ProxyCommandPort<T, C> commandPort,
        ProxyVisualPort<T, F> visualPort,
        List<TargetBinding<?>> targets,
        List<ProxyPlaybackRoot> playbackRoots,
        @Nullable PlaybackCommandApplierFactory playbackCommandApplierFactory
) {

    /**
     * Creates a composition and snapshots both lists. Port instances are retained.
     * @throws NullPointerException if a required component or either list's entries are null
     */
    public ProxyComposition {
        policy = Objects.requireNonNull(policy, "policy");
        inputPort = Objects.requireNonNull(inputPort, "inputPort");
        controllerPort = Objects.requireNonNull(controllerPort, "controllerPort");
        writebackPort = Objects.requireNonNull(writebackPort, "writebackPort");
        commandPort = Objects.requireNonNull(commandPort, "commandPort");
        visualPort = Objects.requireNonNull(visualPort, "visualPort");
        targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        playbackRoots = List.copyOf(Objects.requireNonNull(playbackRoots, "playbackRoots"));
    }

    /**
     * Creates a composition without playback roots or a custom command applier.
     * @param policy logical step policy for the session's scope
     * @param inputPort reads the host after queued commands
     * @param controllerPort prepares input and exposes committed output
     * @param writebackPort applies non-null output to the host after advancement
     * @param commandPort handles queued host commands before observation
     * @param visualPort owns visual binding, maintenance and frame input
     * @param targets logical target bindings, copied in iteration order
     */
    public ProxyComposition(
            LogicalStepPolicy policy,
            ProxyInputPort<T, I> inputPort,
            ProxyControllerPort<I, O> controllerPort,
            ProxyWritebackPort<T, O> writebackPort,
            ProxyCommandPort<T, C> commandPort,
            ProxyVisualPort<T, F> visualPort,
            List<TargetBinding<?>> targets
    ) {
        this(
                policy,
                inputPort,
                controllerPort,
                writebackPort,
                commandPort,
                visualPort,
                targets,
                List.of(),
                null
        );
    }

    /**
     * Creates a composition without playback roots or a custom command applier.
     * @param <T> host element type
     * @param <I> observed input type
     * @param <O> committed output type
     * @param <C> host command type
     * @param <F> visual frame input type
     * @param policy logical step policy for the session's scope
     * @param inputPort reads the host after queued commands
     * @param controllerPort prepares input and exposes committed output
     * @param writebackPort applies non-null output to the host after advancement
     * @param commandPort handles queued host commands before observation
     * @param visualPort owns visual binding, maintenance and frame input
     * @param targets logical target bindings, copied in iteration order
     * @return composition for one host
     */
    public static <T, I, O, C, F> ProxyComposition<T, I, O, C, F> of(
            LogicalStepPolicy policy,
            ProxyInputPort<T, I> inputPort,
            ProxyControllerPort<I, O> controllerPort,
            ProxyWritebackPort<T, O> writebackPort,
            ProxyCommandPort<T, C> commandPort,
            ProxyVisualPort<T, F> visualPort,
            List<TargetBinding<?>> targets
    ) {
        return of(
                policy, inputPort, controllerPort, writebackPort, commandPort, visualPort,
                targets, List.of(), null);
    }

    /**
     * Creates a composition with explicit playback wiring.
     * @param <T> host element type
     * @param <I> observed input type
     * @param <O> committed output type
     * @param <C> host command type
     * @param <F> visual frame input type
     * @param policy logical step policy for the session's scope
     * @param inputPort reads the host after queued commands
     * @param controllerPort prepares input and exposes committed output
     * @param writebackPort applies non-null output to the host after advancement
     * @param commandPort handles queued host commands before observation
     * @param visualPort owns visual binding, maintenance and frame input
     * @param targets logical target bindings, copied in iteration order
     * @param playbackRoots playback root definitions installed when constructing the scope; copied
     * @param playbackCommandApplierFactory custom playback command applier factory, or null to use the scope default
     * @return composition for one host
     */
    public static <T, I, O, C, F> ProxyComposition<T, I, O, C, F> of(
            LogicalStepPolicy policy,
            ProxyInputPort<T, I> inputPort,
            ProxyControllerPort<I, O> controllerPort,
            ProxyWritebackPort<T, O> writebackPort,
            ProxyCommandPort<T, C> commandPort,
            ProxyVisualPort<T, F> visualPort,
            List<TargetBinding<?>> targets,
            List<ProxyPlaybackRoot> playbackRoots,
            @Nullable PlaybackCommandApplierFactory playbackCommandApplierFactory
    ) {
        return new ProxyComposition<>(
                policy, inputPort, controllerPort, writebackPort,
                commandPort, visualPort, targets, playbackRoots,
                playbackCommandApplierFactory);
    }
}
