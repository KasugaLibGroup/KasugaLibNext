package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetPool;
import cn.kycraft.lattice.rendering.models.mc.backend.BackendInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.ModelRenderScheduling;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraCadence;
import cn.kycraft.lattice.rendering.output.gl.FramebufferScope;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.BiConsumer;

/** Sequential detached world views, rendered before the ordinary main view. */
public final class MinecraftWorldViews {
    private static final LinkedHashMap<String, Registration> VIEWS = new LinkedHashMap<>();
    // Replaced only on registration changes. A callback may close or open a view during iteration.
    private static Registration[] snapshot = new Registration[0];
    private static int nextOrdinal;
    private static Registration active;
    private static Object frameToken;
    private static ClientLevel sourceLevel;
    private static boolean lightUpdated;
    private static boolean shutdown;

    private MinecraftWorldViews() {}

    /** Register a producer; attach consumers with MinecraftFrameOutputs.open(viewId, ...). */
    public static Registration register(String viewId, Supplier<WorldCameraView> camera) {
        return register(viewId, camera, CameraRenderSettings.defaults());
    }

    public static Registration register(String viewId, Supplier<WorldCameraView> camera, CameraRenderSettings settings) {
        return register(viewId, camera, settings, false);
    }

    /** A null pose skips this frame, retaining resources and subscriptions until the target returns. */
    public static Registration registerWhenAvailable(String viewId, Supplier<WorldCameraView> camera, CameraRenderSettings settings) {
        return register(viewId, camera, settings, true);
    }

    private static Registration register(String viewId, Supplier<WorldCameraView> camera, CameraRenderSettings settings, boolean optionalPose) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(settings);
        Objects.requireNonNull(viewId, "viewId");
        Objects.requireNonNull(camera, "camera");
        if (shutdown) throw new IllegalStateException("World views shut down");
        if (viewId.isBlank() || viewId.equals(MinecraftFrameOutputs.MAIN_VIEW))
            throw new IllegalArgumentException("Use a non-main view ID");
        if (VIEWS.containsKey(viewId)) throw new IllegalArgumentException("Duplicate view: " + viewId);
        Registration registration = new Registration(viewId, camera, settings, optionalPose);
        VIEWS.put(viewId, registration);
        snapshot = VIEWS.values().toArray(Registration[]::new);
        return registration;
    }

    public static CameraRenderSettings currentSettings() {
        var context = CameraRenderContext.current();
        if (context != null) return context;
        Registration view = active;
        return RenderSystem.isOnRenderThread() && view != null ? view.settings : null;
    }
    public static WorldCameraView currentView() { return active == null ? null : active.view; }
    public static Camera currentCamera() { return active == null ? null : active.camera; }
    public static RenderTarget currentTarget() { return active == null ? null : active.target; }
    public static String currentViewId() { return active == null ? MinecraftFrameOutputs.MAIN_VIEW : active.id; }
    /** Shared across all world views in one host frame; null outside a multi-view frame. */
    public static Object currentFrameToken() { return frameToken; }
    /** Native source level, including while callbacks run with a camera's private level installed. */
    public static ClientLevel sourceLevel() { return frameToken == null ? Minecraft.getInstance().level : sourceLevel; }

    /** Mixin entry. The ordinary world render always runs, including unsupported modes. */
    public static void renderViewsAndMain(GameRenderer renderer, DeltaTracker delta, Runnable main) {
        RenderSystem.assertOnRenderThread();
        Minecraft mc = Minecraft.getInstance();
        if (frameToken != null) throw new IllegalStateException("Recursive world frame");
        Registration[] views = snapshot;
        long now = views.length == 0 ? 0 : System.nanoTime();
        int first = 0;
        while (first < views.length && !views[first].due(now)) first++;
        if (first == views.length) {
            main.run();
            return;
        }
        frameToken = new Object();
        sourceLevel = mc.level;
        lightUpdated = false;
        try {
            for (int index = first; index < views.length; index++) {
                Registration registration = views[index];
                if (index != first && !registration.due(now)) continue;
                registration.picking.clear();
                WorldCameraView view;
                try {
                    view = registration.provider.get();
                    if (view == null && !registration.optionalPose) throw new NullPointerException("Camera provider returned null");
                }
                catch (RuntimeException failure) {
                    registration.failure = failure;
                    registration.close();
                    LogUtils.getLogger().error("Camera provider failed and was detached for {}", registration.id, failure);
                    continue;
                }
                if (registration.closed) continue;
                if (view == null) { if (registration.session != null) registration.session.pause(); continue; }
                try (var ignored = new WorldRenderScope()) {
                    try { registration.resize(view); }
                    catch (RuntimeException failure) {
                        registration.failure = failure;
                        registration.close();
                        LogUtils.getLogger().error("Camera target failed and was detached for {}", registration.id, failure);
                        continue;
                    }
                    try {
                        if (registration.settingsChanged) registration.releaseSession();
                        registration.view = view;
                        active = registration;
                        registration.fog.install();
                        registration.target.bindWrite(true);
                        if (registration.session == null) registration.session = new WorldViewRenderSession(registration.settings);
                        if (!registration.session.ready()) continue;
                        try (var session = registration.session.enter(view, registration.filter)) {
                            ModelRenderScheduling.scheduler().clearFrameMarks();
                            var performance = cn.kycraft.lattice.rendering.output.profile.CameraRenderPassEvent.begin(registration.id, view.width(), view.height());
                            try { renderer.renderLevel(delta); session.finish(); }
                            finally { if (performance != null) performance.finish(mc.level.getChunkSource().getLoadedChunksCount()); }
                            registration.fog = WorldViewFog.capture();
                            // Keep the owning session active until borrowed-frame callbacks finish.
                            if (!registration.closed)
                                MinecraftFrameOutputs.publish(registration.id, view.width(), view.height(), registration.target::blitToScreen);
                        }
                    } catch (Exception failure) {
                        registration.failure = failure;
                        registration.close();
                        LogUtils.getLogger().error("Camera render session failed for {}", registration.id, failure);
                    } finally {
                        active = null;
                        if (registration.closed) registration.release();
                    }
                }
            }
            ModelRenderScheduling.scheduler().clearFrameMarks();
            main.run();
        } finally {
            active = null;
            frameToken = null;
            sourceLevel = null;
        }
    }

    /** Update the light texture once for the entire world frame. */
    public static boolean shouldUpdateLight() {
        if (frameToken == null) return true;
        if (lightUpdated) return false;
        lightUpdated = true;
        return true;
    }

    public static Matrix4f projection(float farPlane) {
        WorldCameraView view = currentView();
        Matrix4f matrix = view.projection(.05f, farPlane, new Matrix4f());
        active.projectionModifier.accept(view, matrix);
        return matrix;
    }

    static void capturePicking(RenderLevelStageEvent event) {
        Registration view = active;
        if (view == null || view.closed || !view.enabled || view.picking.ready() || event.getCamera() != view.camera)
            return;
        // Capture the effective matrices, including projection modifiers. AFTER_LEVEL is the
        // fallback for renderers that skip the block-entity stage.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        view.picking.capture(Minecraft.getInstance().level, CameraRenderContext.currentFilter(),
                event.getPartialTick().getGameTimeDeltaPartialTick(true),
                event.getCamera().getPosition(), event.getProjectionMatrix(), event.getModelViewMatrix());
    }

    static CameraPicking picking(String viewId) {
        Registration registration = VIEWS.get(viewId);
        if (registration == null) throw new IllegalStateException("Camera closed");
        return registration.picking;
    }

    static void setRenderFilter(String viewId, CameraRenderFilter filter) {
        Registration registration = VIEWS.get(viewId);
        if (registration == null) throw new IllegalStateException("Camera closed");
        registration.setRenderFilter(filter);
    }

    /** Drop world references and camera attachments on disconnect/dimension change; retain subscriptions. */
    public static void worldChanged() {
        RenderSystem.assertOnRenderThread();
        try (var ignored = new FramebufferScope(MinecraftFrameOutputs.restorer())) {
            for (Registration view : VIEWS.values()) {
                view.release();
                view.fog = WorldViewFog.initial();
            }
        }
    }

    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        shutdown = true;
        for (Registration view : VIEWS.values().toArray(Registration[]::new)) view.close();
    }

    public static final class Registration implements AutoCloseable {
        private final CameraCadence cadence = new CameraCadence(nextOrdinal++);
        private final String id;
        private final Supplier<WorldCameraView> provider;
        private CameraRenderSettings settings;
        private CameraRenderFilter filter = CameraRenderFilter.ALL;
        private BiConsumer<WorldCameraView, Matrix4f> projectionModifier = (view, matrix) -> {};
        private final boolean optionalPose;
        private boolean settingsChanged;
        private WorldViewRenderSession session;
        private final WorldViewCamera camera = new WorldViewCamera();
        private final CameraPicking picking = new CameraPicking();
        private WorldCameraView view;
        private WorldViewFog fog = WorldViewFog.initial();
        private TextureTarget target;
        private boolean enabled = true;
        private boolean dormant;
        private boolean closed;
        private Throwable failure;

        private Registration(String id, Supplier<WorldCameraView> provider, CameraRenderSettings settings, boolean optionalPose) {
            this.id = id; this.provider = provider; this.settings = settings; this.optionalPose = optionalPose;
        }
        private boolean due(long now) {
            if (!enabled || closed) return false;
            if (!MinecraftFrameOutputs.hasOutputs(id)) {
                if (!dormant && session != null) session.pause();
                dormant = true;
                return false;
            }
            if (dormant) cadence.reset();
            dormant = false;
            return cadence.due(now, settings.framesPerSecond());
        }

        public String viewId() { return id; }
        public boolean isClosed() { return closed; }
        public java.util.Optional<Throwable> failure() { return java.util.Optional.ofNullable(failure); }
        public boolean isEnabled() { return enabled && !closed; }
        public void setProjectionModifier(BiConsumer<WorldCameraView, Matrix4f> modifier) {
            RenderSystem.assertOnRenderThread();
            if (closed) throw new IllegalStateException("Camera closed");
            projectionModifier = Objects.requireNonNull(modifier);
        }
        public CameraRenderSettings renderSettings() { RenderSystem.assertOnRenderThread(); return settings; }

        /** Stores the latest filter for the next render, when terrain changes are applied once. */
        public void setRenderFilter(CameraRenderFilter filter) {
            RenderSystem.assertOnRenderThread();
            if (closed) throw new IllegalStateException("Camera closed");
            this.filter = Objects.requireNonNull(filter, "filter");
        }

        /** Rebuild the owned renderer/assets/shader on the next available frame, after current callbacks finish. */
        public void updateRenderSettings(CameraRenderSettings settings) {
            RenderSystem.assertOnRenderThread();
            if (closed) throw new IllegalStateException("Camera closed");
            Objects.requireNonNull(settings);
            if (this.settings.equals(settings)) return;
            // Changing cadence alone keeps terrain, assets and shader sessions alive.
            if (!this.settings.withFrameRate(settings.framesPerSecond()).equals(settings)) settingsChanged = true;
            this.settings = settings;
            cadence.reset();
        }
        public void setEnabled(boolean enabled) {
            RenderSystem.assertOnRenderThread();
            if (closed) throw new IllegalStateException("Camera closed");
            if (enabled != this.enabled) cadence.reset();
            this.enabled = enabled;
            if (!enabled) picking.clear();
            if (!enabled && session != null) session.pause();
        }

        private void resize(WorldCameraView view) {
            if (target != null && target.width == view.width() && target.height == view.height()) return;
            int maximum = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
            if (view.width() > maximum || view.height() > maximum)
                throw new IllegalArgumentException("Camera exceeds GPU texture size: " + maximum);
            TextureTarget replacement = new TextureTarget(view.width(), view.height(), true, Minecraft.ON_OSX);
            TextureTarget previous = target;
            target = replacement;
            if (previous != null) previous.destroyBuffers();
        }

        private void configureCamera(float partialTick) {
            Minecraft mc = Minecraft.getInstance();
            camera.configure(mc.level, mc.getCameraEntity() == null ? mc.player : mc.getCameraEntity(), partialTick, view);
        }

        @Override public void close() {
            RenderSystem.assertOnRenderThread();
            if (closed) return;
            closed = true;
            VIEWS.remove(id, this);
            snapshot = VIEWS.values().toArray(Registration[]::new);
            if (active != this) {
                try (var ignored = new FramebufferScope(MinecraftFrameOutputs.restorer())) {
                    release();
                }
            }
        }

        private void releaseSession() {
            picking.clear();
            settingsChanged = false;
            if (session != null) {
                try { session.close(); }
                catch (Exception failure) { LogUtils.getLogger().error("Cannot release camera renderer {}", id, failure); }
                finally { session = null; }
            }
        }

        private void release() {
            cadence.reset();
            releaseSession();
            PostProcessTargetPool.releaseView(id);
            if (target != null) { target.destroyBuffers(); target = null; }
            camera.reset();
        }
    }

    public static void configureCamera(float partialTick) { active.configureCamera(partialTick); }
}
