package cn.kycraft.lattice.scripting.mixins;

import cn.kycraft.lattice.scripting.game.client.ScriptCameraClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ScriptFrameReadbackMixin {
    @Inject(method = "runTick", slice = @Slice(from = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;unbindWrite()V")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;getNanos()J", ordinal = 0))
    private void lattice$sampleFrame(CallbackInfo callback) {
        ScriptCameraClient.sampleCurrentFrame();
    }
}
