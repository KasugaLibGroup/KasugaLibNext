package cn.kycraft.lattice.rendering.effect.builtin.light;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.rendering.effect.EffectRenderer;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetPool;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraph;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphContext;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphPassDescriptor;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphTarget;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.lighting.LightTiles;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

final class WorldLightRenderer implements EffectRenderer<WorldLight> {
    private static final PostProcessGraphTarget MAIN = PostProcessGraphTarget.main();
    private static final PostProcessGraphTarget SCENE = PostProcessGraphTarget.managed(WorldLights.id("scene"));
    private static final PostProcessTargetDescriptor VOLUME = PostProcessTargetDescriptor
            .builder(WorldLights.id("half_volume")).screenScale(.5f)
            .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F).build();
    final SpotShadows shadows;
    private final LightTiles tiles = new LightTiles();
    private boolean pointsOnly;
    private int maxTexels;
    private final List<LightFrame> lights = new ArrayList<>();
    private final LightBuffer.Layout layout = new LightBuffer.Layout();
    private final RenderShaderHandle shader;
    private final Matrix4f inverse = new Matrix4f();
    private WorldRenderPipelineContext collected;
    private PostProcessGraph graph;
    private TBOBuffer buffer;
    private ByteBuffer data;

    WorldLightRenderer(RenderPipelineRegistrar registrar) {
        shadows = new SpotShadows(registrar);
        shader = registrar.shader(RenderShaderDescriptor.builder(WorldLights.id("world_lights"), DefaultVertexFormat.BLIT_SCREEN)
                .resource().build()).handle();
    }

    void registerGraph(RenderPipelineRegistrar registrar) {
        graph = PostProcessGraph.builder(WorldLights.id("graph"))
                .target(PostProcessTargetDescriptor.builder(SCENE.id()).screenScale(1).useDepth(true).build())
                .prepare((context, frame) -> ready() && WorldLights.visibleCount() > 0 && !lights.isEmpty()
                        && collected != null && collected.level() == context.world().level()
                        && collected.viewId().equals(context.world().viewId()))
                .pass(PostProcessGraphPassDescriptor.builder(WorldLights.id("capture"), context -> {
                    context.copyColor(MAIN, SCENE, false);
                    context.copyDepth(MAIN, SCENE);
                }).reads(MAIN).writes(SCENE).build())
                .pass(PostProcessGraphPassDescriptor.builder(WorldLights.id("illuminate"), this::draw)
                        .reads(SCENE).writes(MAIN).build()).build();
        registrar.graph(graph, 701);
    }

    boolean ready() { return shader.isReady(); }

    @Override public void begin(WorldRenderPipelineContext context) {
        shadows.endCapture(context);
        lights.clear();
        collected = context;
        pointsOnly = true;
    }

    @Override public void render(WorldLight effect, WorldRenderPipelineContext context) {
        LightFrame frame = effect.frame();
        lights.add(frame);
        LightSource source = frame.source();
        if (source.type() != LightSource.Type.POINT) pointsOnly = false;
    }

    private void draw(PostProcessGraphContext context) {
        WorldRenderPipelineContext world = context.world();
        Vec3 eye = world.camera().getPosition();
        if (maxTexels == 0) maxTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        // The fixed records precede shared mask grids, followed by optional tile headers and indices.
        int bytes = layout.prepare(lights, maxTexels);
        if (bytes == 0) return;
        if (data == null || data.capacity() < bytes) resizeData(bytes);
        data.clear();
        layout.write(data, lights, eye.x, eye.y, eye.z);
        RenderTarget scene = context.read(SCENE);
        inverse.set(world.projectionMatrix()).mul(world.modelViewMatrix());
        int suffix = tiles.prepare(data, layout.count(), inverse, scene.width, scene.height, maxTexels - layout.maskTexels());
        if (suffix > 0) {
            bytes = Math.addExact(bytes, suffix);
            if (data.capacity() < bytes) resizeData(bytes);
            tiles.append(data, layout.count());
        }
        data.flip();
        shadows.render(context.raw(), lights, layout.count(), data);
        if (buffer == null) buffer = new TBOBuffer(() -> 8, bytes, GL15.GL_DYNAMIC_DRAW);
        else if (buffer.getSize() < bytes) buffer.resize(bytes, false);
        buffer.updateAll(data);
        inverse.invert();
        WorldLights.VolumeQuality quality = WorldLights.volumeQuality();
        int tileSize = suffix == 0 ? 0 : LightTiles.TILE_SIZE;
        float partialTick = world.partialTick().getGameTimeDeltaPartialTick(false);
        float rain = world.level().getRainLevel(partialTick);
        if (quality.halfResolution() && !pointsOnly && hasScattering(lights, layout.count(), rain)) {
            RenderTarget fog = context.raw().acquire(VOLUME);
            illuminate(context, scene, scene, fog, tileSize, quality.steps(), 1, rain);
            illuminate(context, scene, fog, context.write(MAIN), tileSize, quality.steps(), 2, rain);
        } else {
            illuminate(context, scene, scene, context.write(MAIN), tileSize, quality.steps(), 0, rain);
        }
    }

    static boolean hasScattering(List<LightFrame> lights, int count, float rain) {
        for (int i = 0; i < count; i++) {
            LightSource light = lights.get(i).source();
            if (!light.hasVolume() || light.intensity() == 0f) continue;
            // The shader mixes two nonnegative densities. Skip only when neither endpoint contributes.
            if ((rain < 1f && light.density() > 0f) || (rain > 0f && light.rainDensity() > 0f)) return true;
        }
        return false;
    }

    private void resizeData(int bytes) {
        ByteBuffer replacement = MemoryUtil.memAlloc(bytes);
        if (data != null) {
            replacement.put(data.flip());
            MemoryUtil.memFree(data);
        }
        data = replacement;
    }

    private void illuminate(PostProcessGraphContext context, RenderTarget scene, RenderTarget fog,
                            RenderTarget output, int tileSize, int steps, int mode, float rain) {
        context.raw().fullscreen(output, shader)
                .colorSampler("SceneSampler", scene)
                .depthSampler("DepthSampler", scene)
                .colorSampler("VolumeSampler", fog)
                .colorSampler("SolidShadow", shadows.target(0, scene))
                .colorSampler("FirstShadow", shadows.target(1, scene))
                .colorSampler("SecondShadow", shadows.target(2, scene))
                .bufferSampler("LightSampler", buffer)
                .uniforms(instance -> {
                    shadows.setIndices(instance);
                    instance.safeGetUniform("InverseViewProjection").set(inverse);
                    instance.safeGetUniform("LightCount").set(layout.count());
                    instance.safeGetUniform("MaskTexels").set(layout.maskTexels());
                    instance.safeGetUniform("TileSize").set(tileSize);
                    instance.safeGetUniform("PointLightsOnly").set(pointsOnly ? 1 : 0);
                    instance.safeGetUniform("VolumeSteps").set(steps);
                    instance.safeGetUniform("VolumeMode").set(mode);
                    instance.safeGetUniform("RainLevel").set(rain);
                }).draw(false);
    }

    void release() {
        lights.clear();
        layout.prepare(lights, 0);
        shadows.release();
        collected = null;
        if (data != null) {
            MemoryUtil.memFree(data);
            data = null;
        }
        if (buffer != null) {
            try {
                buffer.close();
            } catch (Exception exception) {
                throw new IllegalStateException("Failed to release world light buffer", exception);
            } finally {
                buffer = null;
            }
        }
        PostProcessTargetPool.getInstance().release(VOLUME.id());
        for (ResourceLocation target : graph.allocatedTargetIds()) PostProcessTargetPool.getInstance().release(target);
    }
}
