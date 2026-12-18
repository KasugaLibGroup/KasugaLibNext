package test.lattice.modelling.demo.film;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.RegisterRenderPipelinesEvent;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.particle.ParticleInstance;
import cn.kycraft.lattice.rendering.effect.particle.ParticleInstanceBuffer;
import cn.kycraft.lattice.rendering.effect.particle.ParticleRenderPipeline;
import cn.kycraft.lattice.rendering.effect.particle.preset.RainFieldPreset;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineBlendMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineCullMode;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineDepthTest;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineTarget;
import cn.kycraft.lattice.rendering.effect.pipeline.PipelineWriteMask;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Random;

/**
 * One rain volume shared by the films. The preset recycles streaks through one group controller;
 * the pipeline is registered once, so a film only seeds and recentres it.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class FilmRain {
    private static final float[][] FACES = {
            {-0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f},
            {0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f},
            {0.5f, -0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f},
            {-0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, -0.5f},
            {-0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f},
            {-0.5f, -0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f}
    };
    private static final float[] SHADES = {1.0f, 0.55f, 0.82f, 0.68f, 1.1f, 0.4f};
    private static final RainFieldPreset RAIN = new RainFieldPreset(new RainFieldPreset.Settings(
            new Vector3f(20, 14, 20), 1.35f, new Vector3f(0.05f, 0, 0.02f), 0.022f, 0.9f, 1.8f));
    /** Dust motes reuse the same recycled volume: very short, very slow streaks read as floating dust. */
    private static final RainFieldPreset DUST = new RainFieldPreset(new RainFieldPreset.Settings(
            new Vector3f(10, 7, 14), 0.05f, new Vector3f(0.006f, 0, 0.004f), 0.02f, 0.03f, 0.07f));
    private static final Random RANDOM = new Random(0x545944414cL);
    private static ParticleRenderPipeline pipeline;
    private static ParticleRenderPipeline dustPipeline;

    private FilmRain() {
    }

    @SubscribeEvent
    public static void register(RegisterRenderPipelinesEvent event) {
        var descriptor = RenderPipelineDescriptor.builder(id("film/rain"), RenderPhase.AFTER_PARTICLES)
                .priority(310)
                .draw(draw -> draw
                        .vertexFormat(DefaultVertexFormat.POSITION_COLOR)
                        .primitiveMode(VertexFormat.Mode.QUADS)
                        .bufferSize(32768)
                        .sortOnUpload(true)
                        .shaderState(RenderStateShard.POSITION_COLOR_SHADER)
                        .blend(PipelineBlendMode.TRANSLUCENT)
                        .depthTest(PipelineDepthTest.LEQUAL)
                        .cull(PipelineCullMode.DISABLED)
                        .writeMask(PipelineWriteMask.COLOR)
                        .target(PipelineTarget.PARTICLES))
                .build();
        pipeline = event.registrar(id("film")).particles(descriptor, FilmRain::render);
        pipeline.sortBackToFront(true);
        pipeline.controller(RAIN.controller());

        var dustDescriptor = RenderPipelineDescriptor.builder(id("film/dust"), RenderPhase.AFTER_PARTICLES)
                .priority(309)
                .draw(draw -> draw
                        .vertexFormat(DefaultVertexFormat.POSITION_COLOR)
                        .primitiveMode(VertexFormat.Mode.QUADS)
                        .bufferSize(32768)
                        .sortOnUpload(true)
                        .shaderState(RenderStateShard.POSITION_COLOR_SHADER)
                        .blend(PipelineBlendMode.TRANSLUCENT)
                        .depthTest(PipelineDepthTest.LEQUAL)
                        .cull(PipelineCullMode.DISABLED)
                        .writeMask(PipelineWriteMask.COLOR)
                        .target(PipelineTarget.PARTICLES))
                .build();
        dustPipeline = event.registrar(id("film")).particles(dustDescriptor, FilmRain::render);
        dustPipeline.sortBackToFront(true);
        dustPipeline.controller(DUST.controller());
    }

    /** Keeps the streak volume around the camera and tops the group back up to its budget. */
    public static void seed(Vec3 center, int budget) {
        if (pipeline == null) return;
        RAIN.center(new Vector3f((float) center.x, (float) center.y, (float) center.z));
        while (pipeline.activeCount() < budget) {
            pipeline.add(RAIN.create(RANDOM, new Vector4f(0.55f, 0.72f, 1.0f, 0.5f)));
        }
    }

    /** Slow motes for interior light shafts; the volume follows the given centre. */
    public static void seedDust(Vec3 center, int budget) {
        if (dustPipeline == null) return;
        DUST.center(new Vector3f((float) center.x, (float) center.y, (float) center.z));
        while (dustPipeline.activeCount() < budget) {
            dustPipeline.add(DUST.create(RANDOM, new Vector4f(0.97f, 0.93f, 0.86f, 0.30f)));
        }
    }

    public static void clear() {
        if (pipeline != null) pipeline.clear();
        if (dustPipeline != null) dustPipeline.clear();
    }

    public static int count() {
        return pipeline == null ? 0 : pipeline.activeCount();
    }

    private static void render(ParticleInstanceBuffer instances, WorldRenderPipelineContext context) {
        RenderType renderType = context.pipeline().renderType();
        VertexConsumer consumer = context.bufferSource().getBuffer(renderType);
        Vec3 camera = context.camera().getPosition();
        Matrix4f base = new Matrix4f(context.poseStack().last().pose())
                .translate((float) -camera.x, (float) -camera.y, (float) -camera.z);
        Matrix4f transform = new Matrix4f();
        Matrix4f pose = new Matrix4f();
        Vector4f color = new Vector4f();
        for (int index = 0; index < instances.size(); index++) {
            instances.matrix(index, transform);
            instances.color(index, color);
            pose.set(base).mul(transform);
            for (int face = 0; face < FACES.length; face++) {
                quad(consumer, pose, color, SHADES[face], FACES[face]);
            }
        }
        context.bufferSource().endBatch(renderType);
    }

    private static void quad(VertexConsumer consumer, Matrix4f pose, Vector4f color, float shade, float... corners) {
        for (int index = 0; index < 4; index++) {
            int offset = index * 3;
            consumer.addVertex(pose, corners[offset], corners[offset + 1], corners[offset + 2]).setColor(
                    Math.min(1.0f, color.x * shade),
                    Math.min(1.0f, color.y * shade),
                    Math.min(1.0f, color.z * shade),
                    color.w);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("lattice_demo", path);
    }
}
