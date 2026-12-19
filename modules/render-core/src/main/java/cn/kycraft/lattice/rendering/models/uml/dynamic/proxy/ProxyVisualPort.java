package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationRenderPort;

/**
 * Visual subtree owned by one composition. The logical scope remains the owner of revision and
 * logical time; this port only binds targets, publishes frame-domain inputs and releases visuals.
 * @param <T> host element type
 * @param <F> frame input type
 */
public interface ProxyVisualPort<T, F> extends AutoCloseable {

    /**
     * Reports whether required visual resources are available. Called before activation and during recovery.
     * @param element owning host
     * @return true if visual resources are ready
     */
    boolean isReady(T element);

    /**
     * Binds to the render port of the new logical scope during session construction.
     * @param logicalRenderPort render-side access to the session's scope
     */
    void bind(AnimationRenderPort logicalRenderPort);

    /**
     * Applies frame-domain input without advancing the logical scope.
     * @param frame input forwarded by the host
     */
    void publishFrame(F frame);

    /**
     * Runs a visual maintenance pass at the post-advance boundary without a second clock.
     * @param element owning host
     */
    default void tick(T element) {
    }

    /**
     * Quiesces visual activity without releasing ownership; the default does nothing.
     */
    default void suspend() {
    }

    /**
     * Reactivates visual activity when the session starts or recovers; the default does nothing.
     */
    default void resume() {
    }

    /**
     * Builds or adopts a fresh visual subtree. Implementations must keep the old subtree on
     * failure. The default only checks readiness and does not replace anything.
     * @param element owning host
     * @return true if ready to finish recovery
     */
    default boolean rebind(T element) {
        return isReady(element);
    }

    /**
     * Releases owned visual resources at session teardown; the default has nothing to release.
     */
    @Override
    default void close() {
    }

    /**
     * Creates a visual port that is always ready and does not render or retain frame input.
     * @param <T> host element type
     * @param <F> frame input type
     * @return no-op visual port
     */
    static <T, F> ProxyVisualPort<T, F> none() {
        return new ProxyVisualPort<>() {
            @Override
            public boolean isReady(T element) {
                return true;
            }

            @Override
            public void bind(AnimationRenderPort logicalRenderPort) {
            }

            @Override
            public void publishFrame(F frame) {
            }
        };
    }
}
