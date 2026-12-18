package cn.kycraft.lattice.scripting.game.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import cn.kycraft.lattice.rendering.effect.RenderPipelineScope;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineBlendMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineCullMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineDepthTest;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineWriteMask;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.scripting.game.ScriptWorldMesh;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

import java.util.List;
import java.util.Map;

public final class ScriptWorldMeshClient implements ScriptWorldMesh.Mesh {
    private final Level level = ScriptGameClient.level();
    private final RenderPipelineScope scope;
    private final boolean textured;
    private final @Nullable String view;
    private final @Nullable RenderShaderHandle shader;
    private List<ScriptWorldMesh.Vertex> vertices;
    private long frames;
    private boolean enabled = true;

    public ScriptWorldMeshClient(ResourceLocation id, ScriptWorldMesh.Definition definition) {
        vertices = definition.vertices();
        textured = definition.texture() != null;
        view = definition.view();
        scope = RenderPipelineScope.create(id);
        try {
            VertexFormat format = textured ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR;
            shader = definition.shader() == null ? null : scope.shader(RenderShaderDescriptor.builder(id, format)
                    .factory((resources, alias, vertexFormat) -> new ShaderInstance(resources, definition.shader(), vertexFormat))
                    .build()).handle();
            RenderPipelineDescriptor descriptor = RenderPipelineDescriptor.builder(id, RenderPhase.valueOf(definition.phase().name()))
                    .priority(definition.priority())
                    .draw(draw -> {
                        draw.vertexFormat(format).primitiveMode(VertexFormat.Mode.valueOf(definition.primitive().name()))
                                .blend(PipelineBlendMode.valueOf(definition.blend().name()))
                                .depthTest(definition.depthTest() ? PipelineDepthTest.LEQUAL : PipelineDepthTest.NONE)
                                .writeMask(definition.depthWrite() ? PipelineWriteMask.COLOR_AND_DEPTH : PipelineWriteMask.COLOR)
                                .cull(definition.cull() ? PipelineCullMode.ENABLED : PipelineCullMode.DISABLED);
                        if (textured) draw.texture(definition.texture(), false, false);
                        if (shader != null) draw.shader(shader);
                        else draw.shaderState(textured ? new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexColorShader)
                                : RenderStateShard.POSITION_COLOR_SHADER);
                    }).build();
            scope.world(descriptor, this::render);
        } catch (RuntimeException failure) {
            try { scope.close(); }
            catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private void render(WorldRenderPipelineContext context) {
        if (!enabled || vertices.isEmpty() || !ready() || view != null && !view.equals(context.viewId())) return;
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix().set(context.modelViewMatrix());
        try {
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(context.projectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            draw(context);
            frames++;
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
    }

    private void draw(WorldRenderPipelineContext context) {
        Vec3 camera = context.camera().getPosition();
        RenderType type = context.pipeline().renderType();
        VertexConsumer buffer = context.bufferSource().getBuffer(type);
        for (ScriptWorldMesh.Vertex point : vertices) {
            VertexConsumer vertex = buffer.addVertex((float) (point.x() - camera.x),
                    (float) (point.y() - camera.y), (float) (point.z() - camera.z)).setColor(point.color());
            if (textured) vertex.setUv(point.u(), point.v());
        }
        context.bufferSource().endBatch(type);
    }

    private boolean ready() {
        return !isClosed() && (shader == null || shader.isReady());
    }

    @Override public Map<String, Object> snapshot() {
        return Map.of("enabled", enabled, "ready", ready(), "closed", isClosed(), "frames", (double) frames,
                "shaders", ScriptPostProcess.shaderStatuses(shader == null ? List.of() : List.of(shader)),
                "vertexCount", vertices.size());
    }

    @Override public void vertices(List<ScriptWorldMesh.Vertex> replacement) { vertices = replacement; }
    @Override public void enabled(boolean enabled) { this.enabled = enabled; }
    @Override public boolean isClosed() {
        if (ScriptGameClient.currentLevel() != level) close();
        return scope.isClosed();
    }
    @Override public void close() {
        scope.close();
        vertices = List.of();
    }
}
