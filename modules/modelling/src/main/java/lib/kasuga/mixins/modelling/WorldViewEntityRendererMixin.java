package lib.kasuga.mixins.modelling;

import com.mojang.blaze3d.vertex.PoseStack;
import lib.kasuga.rendering.output.mc.CameraRenderContext;
import lib.kasuga.rendering.output.mc.CameraRenderFilter.EntityRule;
import lib.kasuga.rendering.output.mc.MinecraftWorldViews;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class WorldViewEntityRendererMixin {
    @Shadow public Camera camera;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void kasuga$filterEntity(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                     PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        EntityRule rule = CameraRenderContext.currentFilter().entities();
        if (rule == EntityRule.ALL || camera != MinecraftWorldViews.currentCamera()) return;
        Vec3 position = entity.getPosition(partialTick);
        if (!rule.test(position.x, position.y, position.z, entity)) ci.cancel();
    }
}
