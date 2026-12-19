package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Narrow render-phase port for one committed animation target batch.
 *
 * <p>The platform chooses when to sample; the animation scope only exposes the latest completed
 * batch. Implementations must not advance logical time or create a new revision.
 */
@FunctionalInterface
public interface AnimationRenderPort {

    /**
     * Samples the latest committed batch into render targets without advancing playback.
     *
     * @param context frame identity, interpolation fraction and frame-only inputs
     */
    void sample(RenderSampleContext context);
}
