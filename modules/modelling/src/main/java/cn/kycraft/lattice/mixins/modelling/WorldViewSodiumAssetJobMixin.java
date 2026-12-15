package cn.kycraft.lattice.mixins.modelling;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import cn.kycraft.lattice.rendering.output.mc.CameraAssets;
import cn.kycraft.lattice.rendering.output.mc.CameraSceneRenderers;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkJobTyped;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(value = ChunkJobTyped.class, remap = false)
abstract class WorldViewSodiumAssetJobMixin {
    @Unique private CameraAssets lattice$assets;
    @Unique private CameraSceneRenderers lattice$scene;
    @Unique private CameraRenderSettings lattice$settings;
    @Unique private CameraRenderFilter lattice$filter;
    @Inject(method = "<init>", at = @At("RETURN"))
    private void lattice$capture(CallbackInfo ci) {
        lattice$assets = CameraAssets.current();
        lattice$scene = CameraSceneRenderers.current();
        lattice$settings = MinecraftWorldViews.currentSettings();
        lattice$filter = CameraRenderContext.currentFilter();
    }
    @WrapMethod(method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;)V", require = 0)
    private void lattice$assets(ChunkBuildContext context, Operation<Void> original) {
        try (var ignored = CameraAssets.use(lattice$assets);
             var settings = new CameraRenderContext(lattice$settings, lattice$filter);
             var scene = CameraSceneRenderers.use(lattice$scene)) { original.call(context); }
    }
}
