package lib.kasuga.scripting.game.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import lib.kasuga.rendering.effect.RenderPipelineScope;
import lib.kasuga.rendering.effect.post.FullscreenPassBuilder;
import lib.kasuga.rendering.effect.post.PostProcessTargetDescriptor;
import lib.kasuga.rendering.effect.post.graph.PostProcessGraph;
import lib.kasuga.rendering.effect.post.graph.PostProcessGraphPassDescriptor;
import lib.kasuga.rendering.effect.post.graph.PostProcessGraphTarget;
import lib.kasuga.rendering.effect.shader.RenderShaderDescriptor;
import lib.kasuga.rendering.effect.shader.RenderShaderHandle;
import lib.kasuga.rendering.effect.shader.ShaderStatus;
import lib.kasuga.scripting.game.ScriptRenderPipeline;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ScriptPostProcess implements ScriptRenderPipeline.Pipeline {
    private static final PostProcessGraphTarget MAIN = PostProcessGraphTarget.main();
    private final ClientLevel level = ScriptGameClient.level();
    private final RenderPipelineScope scope;
    private final List<RenderShaderHandle> shaders = new ArrayList<>();
    private boolean enabled = true;
    private long frames;

    public ScriptPostProcess(ResourceLocation id, ScriptRenderPipeline.Definition definition) {
        scope = RenderPipelineScope.create(id);
        try {
            install(id, definition);
        } catch (RuntimeException failure) {
            try { scope.close(); }
            catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private void install(ResourceLocation id, ScriptRenderPipeline.Definition definition) {
        ResourceLocation sceneId = id.withSuffix("/scene");
        PostProcessGraphTarget scene = PostProcessGraphTarget.managed(sceneId);
        PostProcessGraph.Builder graph = PostProcessGraph.builder(id)
                .prepare((context, frame) -> ready() && enabled && (definition.view() == null
                        || definition.view().equals(context.world().viewId())));
        boolean depth = definition.passes().stream().anyMatch(stage -> stage.depthSampler() != null);
        graph.target(target(sceneId, 1, depth));
        graph.pass(PostProcessGraphPassDescriptor.builder(id.withSuffix("/capture"), context -> {
            context.copyColor(MAIN, scene, true);
            if (depth) context.copyDepth(MAIN, scene);
        }).reads(MAIN).writes(scene).build());

        PostProcessGraphTarget source = scene;
        for (int i = 0; i < definition.passes().size(); i++) {
            ScriptRenderPipeline.Stage pass = definition.passes().get(i);
            ResourceLocation passId = id.withSuffix("/pass_" + i);
            boolean last = i == definition.passes().size() - 1;
            PostProcessGraphTarget input = source;
            PostProcessGraphTarget output = last ? MAIN : PostProcessGraphTarget.managed(passId);
            if (!last) graph.target(target(passId, pass.scale(), false));
            RenderShaderHandle shader = scope.shader(RenderShaderDescriptor.builder(passId, DefaultVertexFormat.BLIT_SCREEN)
                    .factory((resources, alias, format) -> new ShaderInstance(resources, pass.shader(), format)).build()).handle();
            shaders.add(shader);
            graph.pass(PostProcessGraphPassDescriptor.builder(passId, context -> {
                FullscreenPassBuilder draw = context.fullscreen(output, shader).colorSampler(pass.colorSampler(), context.read(input));
                if (pass.depthSampler() != null) draw.depthSampler(pass.depthSampler(), context.read(scene));
                draw.draw(!last);
                if (last) frames++;
            }).reads(input, pass.depthSampler() == null ? input : scene).writes(output).build());
            source = output;
        }
        scope.graph(graph.build(), definition.priority());
    }

    private static PostProcessTargetDescriptor target(ResourceLocation id, float scale, boolean depth) {
        return PostProcessTargetDescriptor.builder(id).screenScale(scale).useDepth(depth)
                .filter(PostProcessTargetDescriptor.TextureFilter.LINEAR).build();
    }

    private boolean ready() {
        if (ScriptGameClient.currentLevel() != level) return false;
        for (RenderShaderHandle shader : shaders) if (!shader.isReady()) return false;
        return true;
    }

    @Override public boolean isClosed() {
        if (ScriptGameClient.currentLevel() != level) close();
        return scope.isClosed();
    }

    @Override public Map<String, Object> snapshot() {
        List<Map<String, Object>> statuses = new ArrayList<>();
        for (RenderShaderHandle shader : shaders) {
            ShaderStatus status = shader.status();
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("state", status.state().name().toLowerCase(Locale.ROOT));
            snapshot.put("generation", (double) status.generation());
            snapshot.put("error", status.error());
            statuses.add(snapshot);
        }
        return Map.of("enabled", enabled, "ready", ready(), "closed", isClosed(), "frames", (double) frames, "shaders", statuses);
    }

    @Override public void enabled(boolean value) { enabled = value; }
    @Override public void close() { scope.close(); }
}
