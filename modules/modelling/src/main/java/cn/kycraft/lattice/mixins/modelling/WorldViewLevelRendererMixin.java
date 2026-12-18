package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.output.mc.CameraTerrainSections;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.rendering.output.mc.ViewFrustumCache;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Final;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
abstract class WorldViewLevelRendererMixin implements CameraTerrainSections {
    @Shadow private Frustum cullingFrustum;
    @Shadow private ViewArea viewArea;
    @Shadow private SectionRenderDispatcher sectionRenderDispatcher;
    @Shadow @Final private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    @Shadow protected abstract void applyFrustum(Frustum frustum);
    @Shadow public abstract void setSectionDirty(int x, int y, int z);
    @Unique private int lattice$originX = Integer.MIN_VALUE;
    @Unique private int lattice$originZ = Integer.MIN_VALUE;
    @Unique private ViewArea lattice$lastViewArea;
    @Unique private static Boolean lattice$sodium;
    @Unique private final ViewFrustumCache lattice$frustumCache = new ViewFrustumCache();
    @Unique private boolean lattice$frustumDirty = true;

    @Unique private static boolean lattice$hasSodium() {
        if (lattice$sodium == null) lattice$sodium = ModList.get().isLoaded("sodium");
        return lattice$sodium;
    }

    @Override
    public void lattice$invalidateTerrainSection(long packed) {
        if (lattice$hasSodium()) {
            setSectionDirty(SectionPos.x(packed), SectionPos.y(packed), SectionPos.z(packed));
        } else if (viewArea != null) {
            BlockPos origin = SectionPos.of(packed).origin();
            SectionRenderDispatcher.RenderSection section = ((WorldViewAreaAccessor) viewArea).lattice$getRenderSectionAt(origin);
            // Vanilla indexes its grid modulo the view size, so an absent section can alias a visible one.
            if (section != null && origin.equals(section.getOrigin())) section.setDirty(false);
        }
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V"), require = 1)
    private void lattice$viewTerrain(LevelRenderer renderer, Camera camera, Frustum frustum,
                                    boolean captured, boolean spectator, Operation<Void> original) {
        if (MinecraftWorldViews.currentView() == null || lattice$hasSodium() || viewArea == null) {
            original.call(renderer, camera, frustum, captured, spectator);
            return;
        }
        // Vanilla setupRender roots the section grid at minecraft.player, even
        // when Camera is detached. Our renderer must track the actual view.
        var position = camera.getPosition();
        int x = net.minecraft.core.SectionPos.blockToSectionCoord(position.x);
        int z = net.minecraft.core.SectionPos.blockToSectionCoord(position.z);
        if (x != lattice$originX || z != lattice$originZ || viewArea != lattice$lastViewArea) {
            viewArea.repositionCamera(position.x, position.z);
            lattice$originX = x; lattice$originZ = z;
            lattice$lastViewArea = viewArea;
            lattice$frustumDirty = true;
        }
        // Direct frustum checks avoid waiting for a graph rooted at a different pose.
        sectionRenderDispatcher.setCamera(position);
        if (lattice$frustumDirty) {
            visibleSections.clear();
            for (var section : viewArea.sections)
                if (frustum.isVisible(section.getBoundingBox())) visibleSections.add(section);
            lattice$frustumDirty = false;
        }
    }

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;capturedFrustum:Lnet/minecraft/client/renderer/culling/Frustum;"))
    private Frustum lattice$ignoreMainDebugFrustum(Frustum original) {
        return MinecraftWorldViews.currentView() == null ? original : null;
    }

    @Inject(method = "prepareCullFrustum", at = @At("RETURN"))
    private void lattice$refreshVisibility(Vec3 position, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
        if (MinecraftWorldViews.currentFrameToken() == null || lattice$hasSodium()) return;
        // Vanilla's own setup misses FOV/aspect changes. Detached views use the
        // direct section-grid checks above, so avoid a second graph traversal.
        boolean changed = lattice$frustumCache.update(position, view, projection, viewArea);
        if (MinecraftWorldViews.currentView() != null) lattice$frustumDirty |= changed;
        else if (changed) applyFrustum(LevelRenderer.offsetFrustum(cullingFrustum));
    }

    @Inject(method = "shouldShowEntityOutlines", at = @At("HEAD"), cancellable = true)
    private void lattice$noSharedOutlineTarget(CallbackInfoReturnable<Boolean> ci) {
        if (MinecraftWorldViews.currentView() != null) ci.setReturnValue(false);
    }
}
