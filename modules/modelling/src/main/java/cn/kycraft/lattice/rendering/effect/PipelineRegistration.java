package cn.kycraft.lattice.rendering.effect;

import cn.kycraft.lattice.rendering.effect.pipeline.CompiledRenderPipeline;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;

/** Registration of one scheduled world or post-processing callback. */
public interface PipelineRegistration extends RenderRegistration {
    RenderPipelineDescriptor descriptor();

    CompiledRenderPipeline compiledPipeline();
}
