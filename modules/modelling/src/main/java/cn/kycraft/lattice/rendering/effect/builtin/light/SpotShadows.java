package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.client.loading.LoadingIndicator;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.post.PostProcessContext;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetPool;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBackend;
import cn.kycraft.lattice.rendering.models.mc.backend.ModelShadowBatch;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.LatticeShaderInstance;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.output.mc.WorldRenderScope;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/** Four 512px spots per view. Opaque depth survives regardless of the number of transparent sheets. */
final class SpotShadows {
    private static final int SIDE = 512;
    private static final PostProcessTargetDescriptor[] LAYERS = {
            atlas("solid_shadow"), atlas("first_shadow"), atlas("second_shadow")
    };
    private final RenderTarget[] targets = new RenderTarget[LAYERS.length];
    private final int[] indices = new int[4];
    private final AABB[] regions = new AABB[indices.length];
    private final ModelShadowBatch geometry = new ModelShadowBatch();
    private final RenderShaderHandle modelShader;
    private final RenderShaderHandle blockShader;
    private final RenderType modelType;
    private final RenderType blockType;
    private String capturing;

    SpotShadows(RenderPipelineRegistrar registrar) {
        modelShader = registrar.shader(RenderShaderDescriptor.builder(WorldLights.id("model_shadow"),
                RenderState.UML_VERTEX_FORMAT).factory(LatticeShaderInstance::new).build()).handle();
        blockShader = registrar.shader(RenderShaderDescriptor.builder(WorldLights.id("block_shadow"),
                DefaultVertexFormat.BLOCK).resource().build()).handle();
        modelType = type(modelShader, RenderState.UML_VERTEX_FORMAT, RenderState.UML_TEXTURE_STATE);
        blockType = type(blockShader, DefaultVertexFormat.BLOCK, RenderStateShard.BLOCK_SHEET_MIPPED);
        registrar.world(RenderPipelineDescriptor.builder(WorldLights.id("shadow_capture"), RenderPhase.AFTER_SOLID_BLOCKS)
                .build(), world -> {
            geometry.clear();
            capturing = WorldLights.activeCount() > 0 && !IrisCompat.isUsingShaderPack() ? world.viewId() : null;
        });
    }

    private static RenderType type(RenderShaderHandle shader, VertexFormat format,
                                   RenderStateShard.EmptyTextureStateShard texture) {
        return RenderType.create(shader.id().toString(), format, VertexFormat.Mode.QUADS, 256, false, false,
                RenderType.CompositeState.builder().setShaderState(shader.shaderState()).setTextureState(texture)
                        .setCullState(RenderStateShard.NO_CULL).setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                        .setOutputState(RenderState.OIT_TARGET).setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                        .createCompositeState(false));
    }

    private static PostProcessTargetDescriptor atlas(String name) {
        return PostProcessTargetDescriptor.builder(WorldLights.id(name)).fixedSize(SIDE * 2, SIDE * 2)
                .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F).useDepth(true)
                .filter(PostProcessTargetDescriptor.TextureFilter.NEAREST).clearColor(0, 0, 0, 0).build();
    }

    ModelShadowBatch capture() { return capturing == null ? null : geometry; }

    void endCapture(WorldRenderPipelineContext world) {
        if (!world.viewId().equals(capturing)) geometry.clear();
        capturing = null;
    }

    void render(PostProcessContext context, List<LightFrame> lights, int count, ByteBuffer data) {
        Arrays.fill(indices, -1);
        if (IrisCompat.isUsingShaderPack() || !modelShader.isReady() || !blockShader.isReady()
                || LoadingIndicator.snapshot().active()) {
            geometry.clear();
            return;
        }
        int slots = 0;
        for (int i = 0; i < count && slots < indices.length; i++) {
            LightFrame frame = lights.get(i);
            LightSource light = frame.source();
            if (light.type() != LightSource.Type.SPOT || !light.shadows() || light.intensity() <= 0) continue;
            Vector3d p = frame.position();
            double r = light.range() * frame.rangeScale();
            regions[slots] = new AABB(p.x - r, p.y - r, p.z - r, p.x + r, p.y + r, p.z + r);
            indices[slots++] = i;
        }
        if (slots == 0) {
            geometry.clear();
            return;
        }
        try (WorldRenderScope ignored = new WorldRenderScope()) {
            collect(context.world());
            if (geometry.isEmpty()) {
                Arrays.fill(indices, -1);
                return;
            }
            RenderSystem.disableScissor();
            RenderSystem.disableBlend();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            for (int layer = 0; layer < LAYERS.length; layer++) {
                RenderTarget target = context.acquire(LAYERS[layer]);
                targets[layer] = target;
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(false);
                int previous = layer == 2 ? targets[1].getDepthTextureId() : context.mainTarget().getColorTextureId();
                configure(modelShader.require(), layer, previous);
                configure(blockShader.require(), layer, previous);
                for (int slot = 0; slot < slots; slot++) {
                    int index = indices[slot];
                    float range = data.getFloat(index * LightBuffer.BYTES_PER_LIGHT + 12);
                    float slope = Math.abs(data.getFloat(index * LightBuffer.BYTES_PER_LIGHT + 60));
                    float aperture = slope > 1e-6f ? data.getFloat(index * LightBuffer.BYTES_PER_LIGHT + 80) / slope : 0f;
                    float fov = (float) Math.toRadians(2 * lights.get(index).source().outerAngle());
                    // The frustum origin sits at the truncated cone's virtual apex: the cone
                    // angle is unchanged, the near plane skips casters behind the lens, and
                    // the far plane reaches the widened rim.
                    float near = Math.max(Math.min(.025f, range * .01f), aperture * .999f);
                    Matrix4f projection = new Matrix4f().perspective(fov, 1, near, range + aperture);
                    RenderSystem.viewport(slot % 2 * SIDE, slot / 2 * SIDE, SIDE, SIDE);
                    geometry.draw(LightBuffer.spotView(data, index), projection, modelType, blockType, layer != 0);
                }
            }
        } finally {
            geometry.clear();
        }
    }

    private boolean intersects(AABB box) {
        for (int i = 0; i < indices.length && indices[i] >= 0; i++) {
            if (regions[i].intersects(box)) return true;
        }
        return false;
    }

    private void collect(WorldRenderPipelineContext world) {
        MCBackend backend = PipelineRegistry.backend();
        if (backend != null) backend.collectShadows(world, geometry, this::intersects);
        float partial = world.partialTick().getGameTimeDeltaPartialTick(false);
        Vec3 eye = world.camera().getPosition();
        for (WorldLights.ShadowProvider provider : WorldLights.SHADOW_PROVIDERS) {
            provider.collect(world.level(), this::intersects, partial, (pose, snapshot) -> {
                PoseStack stack = new PoseStack();
                stack.mulPose(pose.relativeTo(eye));
                snapshot.render(new MinecraftModelSource.Context(stack, geometry, world.projectionMatrix(),
                        partial, LightTexture.FULL_BRIGHT, world.modelViewMatrix()));
            });
        }
    }

    private static void configure(ShaderInstance shader, int layer, int previous) {
        shader.safeGetUniform("ShadowLayer").set(layer);
        shader.setSampler("PreviousDepth", previous);
    }

    void setIndices(ShaderInstance shader) {
        shader.safeGetUniform("ShadowLights").set(indices[0], indices[1], indices[2], indices[3]);
    }

    RenderTarget target(int layer, RenderTarget fallback) {
        return indices[0] < 0 ? fallback : targets[layer];
    }

    void release() {
        capturing = null;
        geometry.clear();
        Arrays.fill(targets, null);
        for (PostProcessTargetDescriptor descriptor : LAYERS) PostProcessTargetPool.getInstance().release(descriptor.id());
    }
}
