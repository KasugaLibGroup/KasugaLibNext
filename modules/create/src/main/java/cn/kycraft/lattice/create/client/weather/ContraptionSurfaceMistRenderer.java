package cn.kycraft.lattice.create.client.weather;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.client.model.CreateSceneHosts;
import cn.kycraft.lattice.create.client.weather.ContraptionExterior.FogFace;
import cn.kycraft.lattice.create.client.weather.ContraptionWeatherEffects.Fog;
import cn.kycraft.lattice.create.client.weather.ContraptionWeatherEffects.Material;
import cn.kycraft.lattice.rendering.effect.EffectRenderPipeline;
import cn.kycraft.lattice.rendering.effect.EffectRenderer;
import cn.kycraft.lattice.rendering.effect.RegisterRenderPipelinesEvent;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineBlendMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineCullMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineDepthTest;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineTarget;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineWriteMask;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.output.gl.FramebufferScope;
import cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.scene.ScenePose;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

import java.util.List;

public final class ContraptionSurfaceMistRenderer {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "weather/contraption_mist");
    private static final int MAX_QUADS = 24_000;
    private static final int MAX_MIST_PUFFS = 2048;
    private static final int BORDER_STRIDE = 4096;
    private static final int EDGE_SCALE = 1024;
    private static final int BUFFER_SIZE = 65_536;
    // Use a local immediate buffer even when Iris installs a deferred world buffer source.
    private static final MultiBufferSource.BufferSource MIST_BUFFERS =
            MultiBufferSource.immediate(new ByteBufferBuilder(BUFFER_SIZE));
    private static EffectRenderPipeline<ContraptionMistPuff> driftingMist;

    private ContraptionSurfaceMistRenderer() {}

    public static void register(RegisterRenderPipelinesEvent event) {
        RenderPipelineRegistrar registrar = event.registrar(ID);
        RenderShaderHandle shader = registrar.shader(
                RenderShaderDescriptor.standard(ID, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)).handle();
        registrar.world(descriptor(ID, shader, false), context -> {
            if (!IrisCompat.isUsingShaderPack()) render(context, shader);
        });
        registrar.world(descriptor(ID.withSuffix("_iris"), shader, true), context -> {
            if (IrisCompat.isUsingShaderPack()) render(context, shader);
        });
        driftingMist = registrar.effects(descriptor(ID.withSuffix("_drifting"), shader, false),
                false, new PuffRenderer(shader));
        registrar.world(descriptor(ID.withSuffix("_drifting_iris"), shader, true), driftingMist::render);
    }

    static int mistCapacity() {
        return driftingMist == null ? 0 : Math.max(0, MAX_MIST_PUFFS - driftingMist.activeCount());
    }

    static void spawnMist(ContraptionMistPuff puff) {
        driftingMist.spawn(puff);
    }

    private static RenderPipelineDescriptor descriptor(ResourceLocation id, RenderShaderHandle shader, boolean iris) {
        return RenderPipelineDescriptor.builder(id, iris ? RenderPhase.AFTER_LEVEL : RenderPhase.AFTER_PARTICLES)
                .draw(draw -> draw.vertexFormat(DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                        .shader(shader).blend(PipelineBlendMode.TRANSLUCENT).cull(PipelineCullMode.DISABLED)
                        .depthTest(PipelineDepthTest.LEQUAL).writeMask(PipelineWriteMask.COLOR)
                        .target(iris ? PipelineTarget.MAIN : PipelineTarget.PARTICLES)
                        .bufferSize(BUFFER_SIZE).sortOnUpload(true))
                .build();
    }

    private static void setFlowTime(WorldRenderPipelineContext context, RenderShaderHandle shader, float partialTick) {
        float time = (context.level().getGameTime() % 24000L) + partialTick;
        shader.require().safeGetUniform("FlowTime").set(time);
    }

    private static void render(WorldRenderPipelineContext context, RenderShaderHandle shader) {
        List<Fog> fog = ContraptionWeatherEffects.fog();
        if (fog.isEmpty() || !shader.isReady()) return;
        float partialTick = context.partialTick().getGameTimeDeltaPartialTick(false);
        setFlowTime(context, shader, partialTick);
        RenderType type = context.pipeline().renderType();
        VertexConsumer vertices = MIST_BUFFERS.getBuffer(type);
        try {
            drawSurfaceMist(context, fog, partialTick, vertices);
        } finally {
            flush(context, type);
        }
    }

    private static void drawSurfaceMist(WorldRenderPipelineContext context, List<Fog> fog, float partialTick,
                                        VertexConsumer vertices) {
        ClientLevel sourceLevel = MinecraftWorldViews.sourceLevel();
        Vec3 camera = context.camera().getPosition();
        int budget = MAX_QUADS;
        for (Fog effect : fog) {
            AbstractContraptionEntity entity = effect.entity();
            if (entity.level() != sourceLevel || entity.isRemoved() || !entity.isReadyForRender()) continue;
            Contraption contraption = entity.getContraption();
            if (contraption == null) continue;
            AABB bounds = entity.getBoundingBox().inflate(0.8);
            double distance = Math.sqrt(bounds.distanceToSqr(camera));
            float fade = (float) Mth.clamp((ContraptionWeatherEffects.DISTANCE - distance) / 16, 0, 1);
            if (fade <= 0f || context.frustum() != null && !context.frustum().isVisible(bounds)) continue;

            List<FogFace> faces = ContraptionWeatherEffects.exterior(contraption, context.level()).faces();
            if (faces.isEmpty()) continue;
            ScenePose pose = CreateSceneHosts.contraption(entity).pose(partialTick);
            if (pose == null) continue;
            Matrix4f matrix = new Matrix4f(context.poseStack().last().pose()).mul(pose.relativeTo(camera));
            int desiredLayers = distance < 32 ? 8 : 5;
            int layers = Mth.clamp(budget / faces.size(), 2, desiredLayers);
            Material material = Material.forMode(effect.mode());
            float amount = effect.amount() * fade * (effect.drifting() ? 0.55f : 1f);
            float thickness = switch (effect.mode()) {
                case WATER_MIST -> effect.drifting() ? 0.20f : 0.58f;
                case BLOWING_SAND -> 0.65f;
                default -> 0.58f;
            };
            for (FogFace face : faces) {
                ContraptionExterior.Anchor anchor = face.anchor();
                float weight = material.mistWeight(anchor);
                if (weight <= 0f || contraption.isHiddenInPortal(anchor.block())) continue;
                Vec3 exterior = face.center().add(anchor.normal().scale(0.15));
                if (!ContraptionWeatherEffects.canEmit(context.level(), pose.toWorld(exterior), effect.requiresSkyExposure())) continue;
                drawFace(vertices, matrix, face, material, amount * weight, layers, thickness);
                budget -= layers;
                if (budget < layers) break;
            }
            if (budget < 2) break;
        }
    }

    private static boolean afterLevel(WorldRenderPipelineContext context) {
        return context.descriptor().phase().orElseThrow() == RenderPhase.AFTER_LEVEL;
    }

    private static void flush(WorldRenderPipelineContext context, RenderType type) {
        if (!afterLevel(context)) {
            MIST_BUFFERS.endBatch(type);
            return;
        }
        // Iris has resolved its world buffers by AFTER_LEVEL. Blend against the resolved
        // scene while the main target still holds the world's depth.
        // LevelRenderer has already popped the camera rotation from the shader's model-view.
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix().mul(context.modelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        try (FramebufferScope ignored = MinecraftFrameOutputs.preserveFramebuffer()) {
            context.mainRenderTarget().bindWrite(false);
            MIST_BUFFERS.endBatch(type);
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void drawFace(VertexConsumer vertices, Matrix4f matrix, FogFace face, Material material,
                                 float amount, int layers, float thickness) {
        ContraptionExterior.Anchor anchor = face.anchor();
        Direction direction = anchor.face();
        Direction.Axis axis = direction.getAxis();
        int sign = direction.getAxisDirection().getStep();
        AABB box = anchor.box();
        double surface = sign > 0 ? box.max(axis) : box.min(axis);
        double u0 = box.min(face.u());
        double u1 = box.max(face.u());
        double v0 = box.min(face.v());
        double v1 = box.max(face.v());
        for (int layer = 0; layer < layers; layer++) {
            float depth = (layer + 0.45f) / layers;
            double plane = surface + sign * (0.02 + thickness * depth);
            double padding = 0.10 + depth * 0.48;
            double left = (face.borderU() & 1) != 0 ? padding : 0;
            double right = (face.borderU() & 2) != 0 ? padding : 0;
            double bottom = (face.borderV() & 1) != 0 ? padding : 0;
            double top = (face.borderV() & 2) != 0 ? padding : 0;
            float alpha = amount * (1f - depth) * (0.98f / layers);
            int uMin = edgeUv(face.borderU(), left > 0 ? -1 : 0);
            int uMax = edgeUv(face.borderU(), right > 0 ? 2 : 1);
            int vMin = edgeUv(face.borderV(), bottom > 0 ? -1 : 0);
            int vMax = edgeUv(face.borderV(), top > 0 ? 2 : 1);
            vertex(vertices, matrix, face, material, alpha, plane, u0 - left, v0 - bottom, uMin, vMin);
            vertex(vertices, matrix, face, material, alpha, plane, u1 + right, v0 - bottom, uMax, vMin);
            vertex(vertices, matrix, face, material, alpha, plane, u1 + right, v1 + top, uMax, vMax);
            vertex(vertices, matrix, face, material, alpha, plane, u0 - left, v1 + top, uMin, vMax);
        }
    }

    // Each short stores two border flags and the signed coordinate offset by one cell.
    private static int edgeUv(int flags, int coordinate) {
        return flags * BORDER_STRIDE + (coordinate + 1) * EDGE_SCALE;
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, FogFace face, Material color, float alpha,
                               double plane, double u, double v, int borderU, int borderV) {
        Vec3 point = face.point(plane, u, v);
        vertices.addVertex(matrix, (float) point.x, (float) point.y, (float) point.z)
                .setColor(color.red, color.green, color.blue, alpha)
                .setUv((float) u, (float) v).setUv2(borderU, borderV);
    }

    private static final class PuffRenderer implements EffectRenderer<ContraptionMistPuff> {
        private final RenderShaderHandle shader;
        private RenderType type;
        private VertexConsumer vertices;
        private Vec3 camera;
        private float partialTick;

        private PuffRenderer(RenderShaderHandle shader) {
            this.shader = shader;
        }

        @Override
        public boolean shouldRender(WorldRenderPipelineContext context) {
            return shader.isReady() && afterLevel(context) == IrisCompat.isUsingShaderPack();
        }

        @Override
        public void begin(WorldRenderPipelineContext context) {
            partialTick = context.partialTick().getGameTimeDeltaPartialTick(false);
            setFlowTime(context, shader, partialTick);
            camera = context.camera().getPosition();
            type = context.pipeline().renderType();
            vertices = MIST_BUFFERS.getBuffer(type);
        }

        @Override
        public void render(ContraptionMistPuff puff, WorldRenderPipelineContext context) {
            Vec3 position = puff.position(partialTick);
            if (!CameraRenderContext.currentFilter().particles().test(position.x, position.y, position.z)) return;
            Vec3 center = position.subtract(camera);
            float fade = (float) Mth.clamp((ContraptionWeatherEffects.DISTANCE - center.length()) / 16, 0, 1);
            float alpha = puff.opacity(partialTick) * fade;
            if (alpha <= 0f) return;

            Matrix4f matrix = new Matrix4f(context.poseStack().last().pose())
                    .translate((float) center.x, (float) center.y, (float) center.z).rotate(context.camera().rotation());
            float x = puff.halfWidth(partialTick);
            float y = puff.halfHeight(partialTick);
            float noise = puff.noiseOffset();
            Material material = puff.material();
            puffVertex(matrix, -x, -y, noise, noise, -1, -1, alpha, material);
            puffVertex(matrix, x, -y, noise + 3, noise, 2, -1, alpha, material);
            puffVertex(matrix, x, y, noise + 3, noise + 2, 2, 2, alpha, material);
            puffVertex(matrix, -x, y, noise, noise + 2, -1, 2, alpha, material);
        }

        private void puffVertex(Matrix4f matrix, float x, float y, float u, float v, int edgeX, int edgeY,
                                float alpha, Material material) {
            vertices.addVertex(matrix, x, y, 0)
                    .setColor(material.red, material.green, material.blue, alpha)
                    .setUv(u, v).setUv2(edgeUv(3, edgeX), edgeUv(3, edgeY));
        }

        @Override
        public void end(WorldRenderPipelineContext context) {
            try {
                flush(context, type);
            } finally {
                vertices = null;
            }
        }
    }
}
