package cn.kycraft.lattice.rendering.effect;

import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.particle.ParticleBatchRenderer;
import cn.kycraft.lattice.rendering.effect.particle.ParticleRenderPipeline;
import cn.kycraft.lattice.rendering.effect.post.PostProcessPass;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraph;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphRegistration;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.ShaderLoadListener;
import cn.kycraft.lattice.rendering.effect.shader.ShaderRegistration;
import cn.kycraft.lattice.shader.ShaderProgram;
import net.minecraft.resources.ResourceLocation;

/** Shared registration surface used by static mod setup, dynamic content and scripting bridges. */
public interface RenderPipelineRegistrar {
    /** Returns the resource owner namespace used for registrations. */
    ResourceLocation owner();

    /** Registers a shader descriptor with an explicit duplicate policy and load listener. */
    ShaderRegistration shader(
            RenderShaderDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            ShaderLoadListener listener
    );

    /** Registers a shader descriptor, failing on duplicate ids. */
    default ShaderRegistration shader(RenderShaderDescriptor descriptor) {
        return shader(descriptor, DuplicatePolicy.FAIL, ShaderLoadListener.NONE);
    }

    /** Registers a generated shader program on a world render stage. */
    default ShaderRegistration shader(RenderShaderDescriptor descriptor, DuplicatePolicy duplicatePolicy) {
        return shader(descriptor, duplicatePolicy, ShaderLoadListener.NONE);
    }

    /** Convenience overload for a generated {@link ShaderProgram}. */
    default ShaderRegistration shader(ShaderProgram program) {
        return shader(RenderShaderDescriptor.generated(program));
    }

    /** Convenience overload for a generated shader program with an explicit duplicate policy. */
    default ShaderRegistration shader(ShaderProgram program, DuplicatePolicy duplicatePolicy) {
        return shader(RenderShaderDescriptor.generated(program), duplicatePolicy);
    }

    /** Registers a world render pipeline stage. */
    PipelineRegistration world(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            WorldRenderPipeline pipeline
    );

    /** Registers a world render pipeline stage, failing on duplicate ids. */
    default PipelineRegistration world(
            RenderPipelineDescriptor descriptor,
            WorldRenderPipeline pipeline
    ) {
        return world(descriptor, DuplicatePolicy.FAIL, pipeline);
    }

    /** Registers a standalone post-process pass. */
    PipelineRegistration postProcess(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            PostProcessPass pass
    );

    /** Registers a standalone post-process pass, failing on duplicate ids. */
    default PipelineRegistration postProcess(
            RenderPipelineDescriptor descriptor,
            PostProcessPass pass
    ) {
        return postProcess(descriptor, DuplicatePolicy.FAIL, pass);
    }

    /** Registers a post-process graph. */
    PostProcessGraphRegistration graph(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            PostProcessGraph graph
    );

    /** Registers a post-process graph, failing on duplicate ids. */
    default PostProcessGraphRegistration graph(
            RenderPipelineDescriptor descriptor,
            PostProcessGraph graph
    ) {
        return graph(descriptor, DuplicatePolicy.FAIL, graph);
    }

    /** Registers a post-process graph at a priority within the post-process phase. */
    default PostProcessGraphRegistration graph(PostProcessGraph graph, int priority) {
        RenderPipelineDescriptor descriptor = RenderPipelineDescriptor.builder(
                        graph.id(), RenderPhase.POST_PROCESS
                )
                .priority(priority)
                .build();
        return graph(descriptor, graph);
    }

    /** Registers a managed effect pipeline with an explicit renderer and sorting policy. */
    <T extends RenderEffect> EffectRenderPipeline<T> effects(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            boolean sortBackToFront,
            EffectRenderer<T> renderer
    );

    /** Registers a managed effect pipeline with the default duplicate policy. */
    default <T extends RenderEffect> EffectRenderPipeline<T> effects(
            RenderPipelineDescriptor descriptor,
            boolean sortBackToFront,
            EffectRenderer<T> renderer
    ) {
        return effects(descriptor, DuplicatePolicy.FAIL, sortBackToFront, renderer);
    }

    /** Registers an instanced particle pipeline. */
    ParticleRenderPipeline particles(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            ParticleBatchRenderer renderer
    );

    /** Registers an instanced particle pipeline with the default duplicate policy. */
    default ParticleRenderPipeline particles(
            RenderPipelineDescriptor descriptor,
            ParticleBatchRenderer renderer
    ) {
        return particles(descriptor, DuplicatePolicy.FAIL, renderer);
    }
}
