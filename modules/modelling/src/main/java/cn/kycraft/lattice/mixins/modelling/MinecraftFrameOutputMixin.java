package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.rendering.output.mc.MinecraftCameras;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftFrameOutputMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"), require = 1)
    private void lattice$presentFrame(RenderTarget source, int width, int height, Operation<Void> original) {
        MinecraftFrameOutputs.presentMain(width, height,
                (outputWidth, outputHeight) -> original.call(source, outputWidth, outputHeight));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lattice$releaseOutputs(CallbackInfo ci) {
        if (cn.kycraft.lattice.rendering.models.mc.Constants.UI_BACKEND != null)
            cn.kycraft.lattice.rendering.models.mc.Constants.UI_BACKEND.close();
        cn.kycraft.lattice.rendering.effect.builtin.cloud.CloudEffects.shutdown();
        cn.kycraft.lattice.rendering.output.mc.DualCameraDebug.close();
        cn.kycraft.lattice.rendering.output.mc.MinecraftFrameWindows.shutdown();
        MinecraftCameras.shutdown();
        cn.kycraft.lattice.rendering.models.mc.dynamic.animation.MinecraftAnimationTimelines.shutdown();
        MinecraftWorldViews.shutdown();
        MinecraftFrameOutputs.shutdown();
        cn.kycraft.lattice.rendering.models.mc.source.texture.bake.PbrBakeCoordinator.getInstance().shutdown();
    }

    @Inject(method = "getMainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void lattice$worldTarget(CallbackInfoReturnable<RenderTarget> ci) {
        RenderTarget target = MinecraftWorldViews.currentTarget();
        if (target != null) ci.setReturnValue(target);
    }

    @Inject(method = "updateLevelInEngines", at = @At("HEAD"))
    private void lattice$releaseCameraWorld(ClientLevel level, CallbackInfo ci) {
        if (cn.kycraft.lattice.rendering.models.mc.Constants.UI_BACKEND != null)
            cn.kycraft.lattice.rendering.models.mc.Constants.UI_BACKEND.worldChanged();
        MinecraftWorldViews.worldChanged();
    }
}
