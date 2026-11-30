package lib.kasuga.create.client.weather;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import lib.kasuga.KasugaLib;
import lib.kasuga.create.client.model.CreateSceneHosts;
import lib.kasuga.create.client.weather.ContraptionExterior.FogFace;
import lib.kasuga.create.client.weather.ContraptionWeatherEffects.Fog;
import lib.kasuga.create.client.weather.ContraptionWeatherEffects.Material;
import lib.kasuga.create.content.contraption.event.ModifyContraptionWeatherEffectEvent.Mode;
import lib.kasuga.rendering.effect.EffectRenderPipeline;
import lib.kasuga.rendering.effect.EffectRenderer;
import lib.kasuga.rendering.effect.RegisterRenderPipelinesEvent;
import lib.kasuga.rendering.effect.RenderPipelineRegistrar;
import lib.kasuga.rendering.effect.WorldRenderPipelineContext;
import lib.kasuga.rendering.effect.pipeline.PipelineBlendMode;
import lib.kasuga.rendering.effect.pipeline.PipelineCullMode;
import lib.kasuga.rendering.effect.pipeline.PipelineDepthTest;
import lib.kasuga.rendering.effect.pipeline.PipelineTarget;
import lib.kasuga.rendering.effect.pipeline.PipelineWriteMask;
import lib.kasuga.rendering.effect.pipeline.RenderPhase;
import lib.kasuga.rendering.effect.pipeline.RenderPipelineDescriptor;
import lib.kasuga.rendering.effect.shader.RenderShaderDescriptor;
import lib.kasuga.rendering.effect.shader.RenderShaderHandle;
import lib.kasuga.scene.ScenePose;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;

import java.util.List;

@EventBusSubscriber(modid = KasugaLib.MODID, value = Dist.CLIENT)
public final class ContraptionSurfaceMistRenderer {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(KasugaLib.MODID, "weather/contraption_mist");
    private static final int MAX_QUADS = 24_000;
    private static final int MAX_MIST_PUFFS = 2048;
    private static final int BORDER_STRIDE = 4096;
    private static final int EDGE_SCALE = 1024;
    private static EffectRenderPipeline<ContraptionMistPuff> driftingMist;

    private ContraptionSurfaceMistRenderer() {}

    @SubscribeEvent
    public static void register(RegisterRenderPipelinesEvent event) {
        RenderPipelineRegistrar registrar = event.registrar(ID);
        RenderShaderHandle shader = registrar.shader(
                RenderShaderDescriptor.standard(ID, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)).handle();
        registrar.world(descriptor(ID, shader), context -> render(context, shader));
        driftingMist = registrar.effects(descriptor(ID.withSuffix("_drifting"), shader), false, new PuffRenderer(shader));
    }

    static int mistCapacity() {
        return driftingMist == null ? 0 : Math.max(0, MAX_MIST_PUFFS - driftingMist.activeCount());
    }

    static void spawnMist(ContraptionMistPuff puff) {
        driftingMist.spawn(puff);
    }

    private static RenderPipelineDescriptor descriptor(ResourceLocation id, RenderShaderHandle shader) {
        return RenderPipelineDescriptor.builder(id, RenderPhase.AFTER_PARTICLES)
                .draw(draw -> draw.vertexFormat(DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                        .shader(shader).blend(PipelineBlendMode.TRANSLUCENT).cull(PipelineCullMode.DISABLED)
                        .depthTest(PipelineDepthTest.LEQUAL).writeMask(PipelineWriteMask.COLOR)
                        .target(PipelineTarget.PARTICLES).bufferSize(65536).sortOnUpload(true))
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
        Vec3 camera = context.camera().getPosition();
        RenderType type = context.pipeline().renderType();
        VertexConsumer vertices = context.bufferSource().getBuffer(type);
        int budget = MAX_QUADS;
        for (Fog effect : fog) {
            AbstractContraptionEntity entity = effect.entity();
            if (entity.level() != context.level() || entity.isRemoved() || !entity.isReadyForRender()) continue;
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
        context.bufferSource().endBatch(type);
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
        public void begin(WorldRenderPipelineContext context) {
            if (!shader.isReady()) return;
            partialTick = context.partialTick().getGameTimeDeltaPartialTick(false);
            setFlowTime(context, shader, partialTick);
            camera = context.camera().getPosition();
            type = context.pipeline().renderType();
            vertices = context.bufferSource().getBuffer(type);
        }

        @Override
        public void render(ContraptionMistPuff puff, WorldRenderPipelineContext context) {
            if (vertices == null) return;
            Vec3 center = puff.position(partialTick).subtract(camera);
            float fade = (float) Mth.clamp((ContraptionWeatherEffects.DISTANCE - center.length()) / 16, 0, 1);
            float alpha = puff.opacity(partialTick) * fade;
            if (alpha <= 0f) return;

            Matrix4f matrix = new Matrix4f(context.poseStack().last().pose())
                    .translate((float) center.x, (float) center.y, (float) center.z).rotate(context.camera().rotation());
            float x = puff.halfWidth(partialTick);
            float y = x * 0.60f;
            float noise = puff.noiseOffset();
            puffVertex(matrix, -x, -y, noise, noise, -1, -1, alpha);
            puffVertex(matrix, x, -y, noise + 3, noise, 2, -1, alpha);
            puffVertex(matrix, x, y, noise + 3, noise + 2, 2, 2, alpha);
            puffVertex(matrix, -x, y, noise, noise + 2, -1, 2, alpha);
        }

        private void puffVertex(Matrix4f matrix, float x, float y, float u, float v, int edgeX, int edgeY, float alpha) {
            vertices.addVertex(matrix, x, y, 0)
                    .setColor(Material.WATER.red, Material.WATER.green, Material.WATER.blue, alpha)
                    .setUv(u, v).setUv2(edgeUv(3, edgeX), edgeUv(3, edgeY));
        }

        @Override
        public void end(WorldRenderPipelineContext context) {
            if (vertices == null) return;
            context.bufferSource().endBatch(type);
            vertices = null;
        }
    }
}
