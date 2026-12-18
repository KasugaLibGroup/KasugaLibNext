package cn.kycraft.lattice.scripting.game.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import cn.kycraft.lattice.rendering.effect.RenderPipelineScope;
import cn.kycraft.lattice.rendering.effect.post.FullscreenPassBuilder;
import cn.kycraft.lattice.rendering.effect.post.FullscreenPassRenderer;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraph;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphPassDescriptor;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphTarget;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.effect.shader.ShaderStatus;
import cn.kycraft.lattice.scripting.game.ScriptPostProcessPipeline;
import cn.kycraft.lattice.scripting.game.ScriptRenderPipeline;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import cn.kycraft.lattice.shader.ShaderParameter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public final class ScriptPostProcess implements ScriptPostProcessPipeline.Passes {
    private static final PostProcessGraphTarget MAIN = PostProcessGraphTarget.main();
    private record Binding(PostProcessGraphTarget target, String sampler, boolean depth) {}
    private final ClientLevel level = ScriptGameClient.level();
    private final RenderPipelineScope scope;
    private final Map<String, RenderShaderHandle> shaders = new LinkedHashMap<>();
    private final Set<TBOBuffer> buffers = new LinkedHashSet<>();
    private boolean enabled = true;
    private long frames;

    public ScriptPostProcess(ResourceLocation id, ScriptRenderPipeline.Definition definition,
                             Function<ResourceLocation, TBOBuffer> bufferLookup) {
        scope = RenderPipelineScope.create(id);
        try {
            install(id, definition, bufferLookup);
        } catch (RuntimeException failure) {
            try { scope.close(); }
            catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private void install(ResourceLocation id, ScriptRenderPipeline.Definition definition,
                         Function<ResourceLocation, TBOBuffer> bufferLookup) {
        PostProcessGraph.Builder graph = PostProcessGraph.builder(id)
                .prepare((context, frame) -> ready() && enabled && (definition.view() == null
                        || definition.view().equals(context.world().viewId())));
        Map<String, PostProcessGraphTarget> targets = new LinkedHashMap<>();
        targets.put("main", MAIN);
        for (ScriptRenderPipeline.Target target : definition.targets()) {
            ResourceLocation key = id.withSuffix("/" + target.name());
            graph.target(target(key, target.scale(), target.depth()));
            targets.put(target.name(), PostProcessGraphTarget.managed(key));
        }
        List<ResourceLocation> managedPasses = new ArrayList<>();
        for (int i = 0; i < definition.passes().size(); i++) {
            if (!definition.passes().get(i).output().equals("main")) managedPasses.add(id.withSuffix("/pass_" + i));
        }
        for (int i = 0; i < definition.passes().size(); i++) {
            ScriptRenderPipeline.Stage pass = definition.passes().get(i);
            ResourceLocation passId = id.withSuffix("/pass_" + i);
            PostProcessGraphTarget output = targets.get(pass.output());
            List<Binding> inputs = new ArrayList<>();
            for (ScriptRenderPipeline.Input input : pass.inputs()) {
                inputs.add(new Binding(targets.get(input.target()), input.sampler(), input.depth()));
            }
            PostProcessGraphPassDescriptor.Builder builder;
            if (pass.shader() == null) {
                PostProcessGraphTarget input = inputs.getFirst().target();
                builder = PostProcessGraphPassDescriptor.builder(passId, context -> {
                    context.copyColor(input, output, true);
                    if (pass.copyDepth()) context.copyDepth(input, output);
                    if (output.isMain()) frames++;
                });
            } else {
                Map<String, TBOBuffer> passBuffers = new LinkedHashMap<>();
                for (ScriptRenderPipeline.Buffer buffer : pass.buffers()) {
                    TBOBuffer resource = bufferLookup.apply(buffer.resource());
                    passBuffers.put(buffer.sampler(), resource);
                    buffers.add(resource);
                }
                List<String> textureSamplers = new ArrayList<>();
                for (Binding input : inputs) textureSamplers.add(input.sampler());
                for (ScriptRenderPipeline.Texture texture : pass.textures()) textureSamplers.add(texture.sampler());
                RenderShaderDescriptor.Builder descriptor = RenderShaderDescriptor.builder(passId, DefaultVertexFormat.BLIT_SCREEN)
                        .factory((resources, alias, format) -> {
                            ShaderInstance instance = new ShaderInstance(resources, pass.shader(), format);
                            try {
                                FullscreenPassRenderer.validateTextureSamplers(instance, textureSamplers);
                                return instance;
                            } catch (RuntimeException failure) {
                                instance.close();
                                throw failure;
                            }
                        });
                for (ShaderParameter uniform : pass.uniforms()) descriptor.expose(uniform);
                RenderShaderHandle shader = scope.shader(descriptor.build()).handle();
                shaders.put(pass.output(), shader);
                builder = PostProcessGraphPassDescriptor.builder(passId, context -> {
                    FullscreenPassBuilder draw = context.fullscreen(output, shader);
                    for (Binding input : inputs) {
                        if (input.depth()) draw.depthSampler(input.sampler(), context.read(input.target()));
                        else draw.colorSampler(input.sampler(), context.read(input.target()));
                    }
                    for (ScriptRenderPipeline.Texture texture : pass.textures()) {
                        draw.textureSampler(texture.sampler(), Minecraft.getInstance().getTextureManager()
                                .getTexture(texture.resource()).getId());
                    }
                    passBuffers.forEach(draw::bufferSampler);
                    draw.draw(!output.isMain());
                    if (output.isMain()) frames++;
                });
            }
            for (Binding input : inputs) builder.reads(input.target());
            if (output.isMain()) builder.after(managedPasses.toArray(ResourceLocation[]::new));
            graph.pass(builder.writes(output).build());
        }
        scope.graph(graph.build(), definition.priority());
    }

    private static PostProcessTargetDescriptor target(ResourceLocation id, float scale, boolean depth) {
        return PostProcessTargetDescriptor.builder(id).screenScale(scale).useDepth(depth)
                .filter(PostProcessTargetDescriptor.TextureFilter.LINEAR).build();
    }

    private boolean ready() {
        if (ScriptGameClient.currentLevel() != level) return false;
        for (TBOBuffer buffer : buffers) if (buffer.isClosed()) return false;
        for (RenderShaderHandle shader : shaders.values()) if (!shader.isReady()) return false;
        return true;
    }

    @Override public boolean isClosed() {
        if (ScriptGameClient.currentLevel() != level) close();
        return scope.isClosed();
    }

    @Override public Map<String, Object> snapshot() {
        boolean closed = isClosed();
        return Map.of("enabled", enabled, "ready", !closed && ready(), "closed", closed, "frames", (double) frames,
                "shaders", shaderStatuses(shaders.values()));
    }

    static List<Map<String, Object>> shaderStatuses(Iterable<RenderShaderHandle> shaders) {
        List<Map<String, Object>> statuses = new ArrayList<>();
        for (RenderShaderHandle shader : shaders) {
            ShaderStatus status = shader.status();
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("state", status.state().name().toLowerCase(Locale.ROOT));
            snapshot.put("generation", (double) status.generation());
            snapshot.put("error", status.error());
            statuses.add(snapshot);
        }
        return statuses;
    }

    @Override public void setUniform(String output, String name, double[] values) {
        RenderShaderHandle shader = shaders.get(output);
        if (shader == null) throw new IllegalArgumentException("No shader writes post-process target: " + output);
        shader.parameters().set(name, values);
    }

    @Override public List<Double> uniform(String output, String name) {
        RenderShaderHandle shader = shaders.get(output);
        if (shader == null) throw new IllegalArgumentException("No shader writes post-process target: " + output);
        double[] values = shader.parameters().values(name);
        List<Double> result = new ArrayList<>(values.length);
        for (double value : values) result.add(value);
        return List.copyOf(result);
    }

    @Override public void enabled(boolean value) { enabled = value; }
    @Override public void close() { scope.close(); }
}
