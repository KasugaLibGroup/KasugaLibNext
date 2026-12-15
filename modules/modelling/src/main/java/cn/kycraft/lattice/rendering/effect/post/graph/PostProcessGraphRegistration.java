package cn.kycraft.lattice.rendering.effect.post.graph;

import cn.kycraft.lattice.rendering.effect.PipelineRegistration;

/** Owned registration of one validated post-processing graph. */
public interface PostProcessGraphRegistration extends PipelineRegistration {
    PostProcessGraph graph();
}
