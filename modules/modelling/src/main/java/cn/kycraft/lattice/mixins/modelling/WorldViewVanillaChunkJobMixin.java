package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.rendering.output.mc.CameraAssets;
import cn.kycraft.lattice.rendering.output.mc.CameraSceneRenderers;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.concurrent.CompletableFuture;

@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class WorldViewVanillaChunkJobMixin {
    @Unique private CameraAssets lattice$assets;
    @Unique private CameraSceneRenderers lattice$scene;
    @Unique private CameraRenderSettings lattice$settings;
    @Unique private CameraRenderFilter lattice$filter;
    @Unique private boolean lattice$captured, lattice$running, lattice$released;
    @Inject(method = "<init>*", at = @At("RETURN"))
    private void lattice$capture(CallbackInfo ci) {
        if (lattice$captured) return;
        lattice$captured = true;
        lattice$assets = CameraAssets.current(); lattice$scene = CameraSceneRenderers.current();
        lattice$settings = MinecraftWorldViews.currentSettings();
        lattice$filter = CameraRenderContext.currentFilter();
        if (lattice$assets != null) lattice$assets.retain();
    }
    @WrapMethod(method = "doTask")
    private CompletableFuture<?> lattice$build(SectionBufferBuilderPack buffers, Operation<CompletableFuture<?>> original) {
        synchronized (this) {
            if (lattice$released) return original.call(buffers); // Already cancelled: vanilla returns without rebuilding.
            lattice$running = true;
        }
        try (var assets = CameraAssets.use(lattice$assets); var scene = CameraSceneRenderers.use(lattice$scene);
             var settings = new CameraRenderContext(lattice$settings, lattice$filter)) { return original.call(buffers); }
        finally { synchronized (this) { lattice$running = false; lattice$release(); } }
    }
    @Inject(method = "cancel", at = @At("RETURN"))
    private void lattice$cancel(CallbackInfo ci) {
        synchronized (this) { if (!lattice$running) lattice$release(); }
    }
    @Unique private void lattice$release() {
        if (lattice$released) return;
        lattice$released = true;
        if (lattice$assets != null) Minecraft.getInstance().execute(lattice$assets::close);
    }
}
