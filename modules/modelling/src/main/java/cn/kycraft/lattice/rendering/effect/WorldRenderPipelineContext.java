package cn.kycraft.lattice.rendering.effect;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.effect.pipeline.CompiledRenderPipeline;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.culling.Frustum;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;

/**
 * Immutable view of the state exposed to one world render pipeline invocation.
 *
 * @param descriptor the pipeline registration that triggered this invocation
 * @param pipeline the compiled pipeline
 * @param stage the NeoForge render-level stage
 * @param minecraft the client instance
 * @param level the client level being rendered
 * @param levelRenderer the active level renderer
 * @param poseStack the current pose stack
 * @param modelViewMatrix the camera model-view matrix
 * @param projectionMatrix the projection matrix
 * @param renderTick the interpolation tick
 * @param partialTick partial tick accessor
 * @param camera the active camera
 * @param frustum the current view frustum
 * @param renderBuffers the client render buffers
 * @param bufferSource the shared buffer source
 * @param mainRenderTarget the current main render target
 * @param viewId identifier of the logical world view producing this context
 */
public record WorldRenderPipelineContext(
        RenderPipelineDescriptor descriptor,
        CompiledRenderPipeline pipeline,
        RenderLevelStageEvent.Stage stage,
        Minecraft minecraft,
        ClientLevel level,
        LevelRenderer levelRenderer,
        PoseStack poseStack,
        Matrix4f modelViewMatrix,
        Matrix4f projectionMatrix,
        int renderTick,
        DeltaTracker partialTick,
        Camera camera,
        Frustum frustum,
        RenderBuffers renderBuffers,
        MultiBufferSource.BufferSource bufferSource,
        RenderTarget mainRenderTarget,
        String viewId
) {

    /** Compatibility constructor; snapshot the current view rather than consulting it later. */
    public WorldRenderPipelineContext(RenderPipelineDescriptor descriptor, CompiledRenderPipeline pipeline,
            RenderLevelStageEvent.Stage stage, Minecraft minecraft, ClientLevel level, LevelRenderer levelRenderer,
            PoseStack poseStack, Matrix4f modelViewMatrix, Matrix4f projectionMatrix, int renderTick,
            DeltaTracker partialTick, Camera camera, Frustum frustum, RenderBuffers renderBuffers,
            MultiBufferSource.BufferSource bufferSource, RenderTarget mainRenderTarget) {
        this(descriptor, pipeline, stage, minecraft, level, levelRenderer, poseStack, modelViewMatrix,
                projectionMatrix, renderTick, partialTick, camera, frustum, renderBuffers, bufferSource,
                mainRenderTarget, MinecraftWorldViews.currentViewId());
    }

    static WorldRenderPipelineContext from(RenderLevelStageEvent event, Minecraft minecraft,
                                           RenderPipelineDescriptor descriptor,
                                           CompiledRenderPipeline pipeline) {
        return new WorldRenderPipelineContext(
                descriptor,
                pipeline,
                event.getStage(),
                minecraft,
                minecraft.level,
                event.getLevelRenderer(),
                event.getPoseStack(),
                event.getModelViewMatrix(),
                event.getProjectionMatrix(),
                event.getRenderTick(),
                event.getPartialTick(),
                event.getCamera(),
                event.getFrustum(),
                minecraft.renderBuffers(),
                minecraft.renderBuffers().bufferSource(),
                minecraft.getMainRenderTarget()
        );
    }
}
