package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.PreviewRenderBuffers;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.rendering.models.mc.scene.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPoseBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RebindablePoseDriver;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;

/** Private UML instance for composition with Minecraft geometry in a shared depth target. */
public final class UmlPreviewSource implements MinecraftModelSource {
    private final Supplier<Model> source;
    private final boolean world;
    private Model asset;
    private ModelInstance instance;
    private BackendInstance gpu;
    private ModelBounds bounds;
    private boolean closed;

    public UmlPreviewSource(Supplier<Model> source) {
        this(source, false);
    }

    private UmlPreviewSource(Supplier<Model> source, boolean world) {
        this.source = Objects.requireNonNull(source);
        this.world = world;
    }

    /** Composes directly into the world pass, using its shader pack when active. */
    public static UmlPreviewSource forWorld(Supplier<Model> source) {
        return new UmlPreviewSource(source, true);
    }
    @Nullable public ModelInstance instance() { return instance; }

    /** Resolve the CPU instance on the client thread without starting a draw or allocating a GPU backend. */
    @Nullable public ModelInstance prepareInstance() {
        if (closed) return null;
        Model next = source.get();
        if (next == asset) return instance;
        if (next == null) {
            release();
            return null;
        }
        ModelBounds nextBounds = null;
        for (Vertex vertex : next.getVertices()) {
            Vector3f point = vertex.getPosition();
            if (!point.isFinite()) throw new IllegalArgumentException("Non-finite UML vertex");
            ModelBounds vertexBounds = new ModelBounds(point.x, point.y, point.z, point.x, point.y, point.z);
            nextBounds = nextBounds == null ? vertexBounds : nextBounds.union(vertexBounds);
        }
        ModelInstance fresh = new ModelInstance(next, new Transform(), null, null,
                new MaterialSetInstance(next.getMaterialSet()), null);
        try {
            if (instance != null) {
                instance.getSkeletonInstance().copyMissingBoneVisibilityTo(fresh.getSkeletonInstance());
                if (instance.getPoseDriver() instanceof ModelPoseBinding binding && binding.source() instanceof RebindablePoseDriver) {
                    binding.rebind(fresh);
                }
            }
            fresh.updateImmediate();
            release();
        } catch (RuntimeException | Error failure) {
            fresh.close();
            throw failure;
        }
        asset = next;
        instance = fresh;
        bounds = nextBounds == null ? new ModelBounds(-.5, -.5, -.5, .5, .5, .5) : nextBounds;
        return instance;
    }

    @Override public Snapshot snapshot(LayerLayout layout, float partialTick) {
        if (prepareInstance() == null) return null;
        return new Snapshot(bounds, List.of(new Part("uml", 0, bounds, context -> {
            if (gpu == null) gpu = new BackendInstance(instance, ForkJoinPool.commonPool(), false, !world);
            instance.sample(context.partialTick());
            gpu.updateLightData(context.packedLight(), OverlayTexture.NO_OVERLAY, 1);
            boolean iris = world && BackendInstance.isIrisEnabled();
            ModelShadowBatch shadows = context.buffers() instanceof PreviewRenderBuffers preview
                    ? preview.capture() : world ? WorldLights.shadowBatch() : null;
            for (ModelRenderPass pass : ModelRenderPass.values()) {
                RenderType type = iris ? RenderState.getRenderType(true, pass) : Types.TYPES[pass.ordinal()];
                if (!gpu.prepareDraw(pass, type)) continue;
                gpu.drawPreparedBuffer(pass, context.pose().last(), type, context.modelView(), context.projection(),
                        0, instance.getAmbientLightEnhancement(), OitRenderer.NORMAL);
                if (shadows != null && !iris) shadows.record(gpu, context.pose().last(), pass);
            }
        })));
    }

    private void release() {
        var previousGpu = gpu; var previousInstance = instance;
        gpu = null; instance = null; asset = null; bounds = null;
        try { if (previousGpu != null) previousGpu.close(); }
        catch (Exception e) { throw new IllegalStateException("Cannot release UML preview", e); }
        finally { if (previousInstance != null) previousInstance.close(); }
    }
    @Override public void close() {
        if (closed) return;
        closed = true; release();
    }

    private static final class Types {
        private static final RenderStateShard.OutputStateShard TARGET =
                new RenderStateShard.OutputStateShard("lattice_ui_model_target", () -> {}, () -> {});
        private static final RenderStateShard.TransparencyStateShard ALPHA = new RenderStateShard.TransparencyStateShard(
                "lattice_ui_model_alpha", () -> {
                    RenderSystem.enableBlend();
                    RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                            GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }, () -> { RenderSystem.disableBlend(); RenderSystem.defaultBlendFunc(); });
        private static final RenderType[] TYPES = java.util.Arrays.stream(ModelRenderPass.values()).<RenderType>map(pass ->
                RenderType.create("lattice_ui_model_" + pass.name().toLowerCase(java.util.Locale.ROOT),
                        RenderState.UML_VERTEX_FORMAT, VertexFormat.Mode.QUADS, 256, true, pass == ModelRenderPass.TRANSLUCENT,
                        RenderType.CompositeState.builder().setShaderState(RenderState.UML_SHADER)
                                .setTextureState(RenderState.UML_TEXTURE_STATE)
                                .setTransparencyState(pass == ModelRenderPass.TRANSLUCENT ? ALPHA : RenderStateShard.NO_TRANSPARENCY)
                                .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST).setCullState(RenderStateShard.CULL)
                                .setLightmapState(RenderStateShard.LIGHTMAP).setOverlayState(RenderStateShard.OVERLAY)
                                .setOutputState(TARGET).setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                                .createCompositeState(false))).toArray(RenderType[]::new);
    }
}
