package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.mixins.modelling.WorldViewMinecraftAccessor;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.core.SectionPos;
import java.io.IOException;
import java.util.Objects;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.mc.stream.CameraChunkClient;
import net.minecraft.client.multiplayer.ClientLevel;

/** Render-thread ownership of one terrain renderer and its optional Iris session. */
final class WorldViewRenderSession implements AutoCloseable {
    private final RenderBuffers buffers;
    private LevelRenderer renderer;
    private CameraSceneRenderers scene;
    private final CameraShaderSession iris;
    private final CameraAssets assets;
    private CameraChunkClient.Session world;
    private final CameraRenderSettings settings;
    private CameraRenderFilter.BlockRule compiledBlocks = CameraRenderFilter.BlockRule.ALL;
    private boolean compiledWithTreesHidden;
    private boolean closed;

    WorldViewRenderSession(CameraRenderSettings settings) throws IOException {
        this.settings = settings;
        iris = IrisCompat.openCamera(settings.shader());
        CameraAssets acquired = null;
        try {
            acquired = CameraAssets.acquire(settings);
            buffers = new RenderBuffers(1);
            ((CameraBufferPool) buffers.sectionBufferPool()).lattice$own();
            assets = acquired;
        } catch (RuntimeException failure) {
            if (acquired != null) acquired.close();
            if (iris != null) try { iris.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
    boolean ready() {
        if (!assets.ready()) return false;
        if (renderer == null) {
            scene = new CameraSceneRenderers(assets);
            renderer = new LevelRenderer(Minecraft.getInstance(), scene.entities, scene.blockEntities, buffers);
        }
        return true;
    }
    Scope enter(WorldCameraView view, CameraRenderFilter filter) {
        RenderSystem.assertOnRenderThread();
        if (closed) throw new IllegalStateException("Camera render session closed");
        return new Scope(view, filter);
    }
    final class Scope implements AutoCloseable {
        private final Minecraft mc = Minecraft.getInstance();
        private final WorldViewMinecraftAccessor access = (WorldViewMinecraftAccessor) mc;
        private final LevelRenderer previousRenderer = mc.levelRenderer;
        private final ClientLevel previousLevel = mc.level;
        private final RenderBuffers previousBuffers = access.lattice$getRenderBuffers();
        private final CameraShaderSession.Scope irisScope;
        private final CameraAssets.Scope assetScope;
        private final CameraRenderContext context;
        private final CameraSceneRenderers.Scope sceneScope;
        private boolean restored;
        private Scope(WorldCameraView view, CameraRenderFilter filter) {
            access.lattice$setLevelRenderer(renderer);
            access.lattice$setRenderBuffers(buffers);
            context = new CameraRenderContext(settings);
            assetScope = assets.enter();
            sceneScope = CameraSceneRenderers.use(scene);
            CameraShaderSession.Scope entered;
            try { entered = iris == null ? null : iris.enter(); }
            catch (RuntimeException failure) {
                sceneScope.close(); assetScope.close(); context.close();
                access.lattice$setRenderBuffers(previousBuffers);
                access.lattice$setLevelRenderer(previousRenderer);
                throw failure;
            }
            irisScope = entered;
            try {
                if (view != null) {
                    if (world == null) {
                        world = new CameraChunkClient.Session(previousLevel, renderer, settings.renderDistance());
                        renderer.setLevel(world.level);
                    } else {
                        invalidateTerrain(view, filter);
                    }
                    world.update(view, previousLevel);
                    compiledBlocks = filter.blocks();
                    compiledWithTreesHidden = filter.hideTrees();
                    CameraRenderFilter.BlockRule trees = world.treeFilter(filter.hideTrees());
                    context.useFilter(filter.hideTrees() ? filter.withBlocks((x, y, z, state) ->
                            trees.test(x, y, z, state) && filter.blocks().test(x, y, z, state)) : filter);
                }
                if (world != null) mc.level = world.level;
                if (irisScope != null) irisScope.beginFrame();
            } catch (RuntimeException failure) { close(); throw failure; }
        }
        void finish() {
            if (iris != null) iris.finish();
        }
        @Override public void close() {
            if (restored) return;
            restored = true;
            try { if (irisScope != null) irisScope.close(); }
            finally {
                sceneScope.close(); assetScope.close(); context.close();
                mc.level = previousLevel;
                access.lattice$setRenderBuffers(previousBuffers);
                access.lattice$setLevelRenderer(previousRenderer);
            }
        }
    }
    private void invalidateTerrain(WorldCameraView view, CameraRenderFilter filter) {
        CameraRenderFilter.BlockRule next = filter.blocks();
        if (compiledWithTreesHidden != filter.hideTrees() || !Objects.equals(
                CameraRenderFilter.unboundedRule(compiledBlocks), CameraRenderFilter.unboundedRule(next))) {
            renderer.allChanged();
        } else if (!Objects.equals(compiledBlocks, next)) {
            for (long section : CameraBlockBounds.changedSections(
                    CameraRenderFilter.blockBounds(compiledBlocks), CameraRenderFilter.blockBounds(next),
                    SectionPos.blockToSectionCoord(view.x()), SectionPos.blockToSectionCoord(view.z()),
                    settings.renderDistance() + 1, world.level.getMinSection(), world.level.getMaxSection())) {
                ((CameraTerrainSections) renderer).lattice$invalidateTerrainSection(section);
            }
        }
    }

    void pause() { if (world != null) world.pause(); }
    @Override public void close() throws IOException {
        RenderSystem.assertOnRenderThread();
        if (closed) return;
        IOException failure = null;
        Scope scope = null;
        try {
            try { scope = enter(null, CameraRenderFilter.ALL); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
            // Stop terrain workers first; borrowed vanilla builder packs are freed on return.
            if (renderer != null) {
                try { renderer.setLevel(null); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
                try { renderer.close(); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
            }
            if (world != null) try { world.close(); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
            if (iris != null) try { iris.close(); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
            try { assets.close(); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
        } finally {
            closed = true;
            if (scope != null) try { scope.close(); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
            try { CameraNativeResources.close(renderer, buffers); } catch (Exception cause) { failure = cleanupFailure(failure, cause); }
        }
        if (failure != null) throw failure;
    }
    private static IOException cleanupFailure(IOException first, Exception cause) {
        if (first == null) return new IOException("Cannot release camera render session", cause);
        first.addSuppressed(cause); return first;
    }
}
