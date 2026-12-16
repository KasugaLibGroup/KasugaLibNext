package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.PositionRule;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ParticleEngine.class)
abstract class WorldViewParticleEngineMixin {
    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"))
    private void lattice$filterParticle(Particle particle, VertexConsumer vertices, Camera camera,
                                       float partialTick, Operation<Void> original) {
        PositionRule rule = CameraRenderContext.currentFilter().particles();
        if (rule != PositionRule.ALL) {
            Vec3 position = particle.getPos();
            if (!rule.test(position.x, position.y, position.z)) return;
        }
        original.call(particle, vertices, camera, partialTick);
    }
}
