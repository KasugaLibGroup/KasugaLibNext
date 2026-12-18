package cn.kycraft.lattice.rendering.effect;

/** GPU-side renderer shared by every instance in an effect pipeline. */
public interface EffectRenderer<T extends RenderEffect> {

    /** Whether this renderer participates in the current world pass. */
    default boolean shouldRender(WorldRenderPipelineContext context) { return true; }

    default void begin(WorldRenderPipelineContext context) {}

    void render(T effect, WorldRenderPipelineContext context);

    default void end(WorldRenderPipelineContext context) {}
}
