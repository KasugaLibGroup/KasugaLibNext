package cn.kycraft.lattice.compat.iris.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import cn.kycraft.lattice.rendering.output.mc.iris.CameraIrisSession;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkJobTyped;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo @Mixin(value = ChunkJobTyped.class, remap = false)
abstract class WorldViewIrisChunkJobMixin {
    @Unique private WorldRenderingSettings lattice$materials;
    @Inject(method = "<init>", at = @At("RETURN"))
    private void lattice$irisCaptureMaterials(CallbackInfo ci) { lattice$materials = CameraIrisSession.currentMaterials(); }
    @WrapMethod(method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;)V")
    private void lattice$irisWorkerMaterials(ChunkBuildContext context, Operation<Void> original) throws Exception {
        try (var ignored = CameraIrisSession.useMaterials(lattice$materials)) { original.call(context); }
    }
}
