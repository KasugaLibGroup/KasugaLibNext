package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameOutputRouter;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationPlayer;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraState;
import cn.kycraft.lattice.rendering.output.camera.CameraType;
import cn.kycraft.lattice.rendering.output.camera.CameraProjection;
import cn.kycraft.lattice.rendering.output.gl.FramePreviewWindow;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.function.Supplier;

/** Preview completed views in independent native windows; all operations belong to the MC render thread. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class MinecraftFrameWindows {
    private static final LinkedHashSet<WindowOutput> WINDOWS = new LinkedHashSet<>();
    private MinecraftFrameWindows() {}

    /** Closing this window only detaches its subscription; it does not own the source camera. */
    public static WindowOutput open(String viewId, FramePreviewWindow.Options options) {
        return open(viewId, FrameOutputMode.MIRROR, options);
    }

    public static WindowOutput open(String viewId, FrameOutputMode mode, FramePreviewWindow.Options options) {
        RenderSystem.assertOnRenderThread();
        var output = new WindowOutput(options);
        try {
            output.source = MinecraftFrameOutputs.open(viewId, mode, frame -> output.display.present(frame.resource()));
            WINDOWS.add(output); return output;
        } catch (RuntimeException failure) { output.display.close(); throw failure; }
    }

    /** Owns both camera and window. The provider's output size follows the window framebuffer, including DPI changes. */
    public static WindowCamera createCamera(String viewId, Supplier<WorldCameraView> pose,
                                             CameraRenderSettings settings, FramePreviewWindow.Options options) {
        RenderSystem.assertOnRenderThread();
        java.util.Objects.requireNonNull(pose, "pose");
        var output = new WindowCamera(options);
        try {
            output.camera = MinecraftCameras.create(viewId, () -> output.windowPose(pose.get()), settings,
                    frame -> output.display.present(frame.resource()));
            output.source = output.camera; WINDOWS.add(output); return output;
        } catch (RuntimeException failure) { output.display.close(); throw failure; }
    }
    @SubscribeEvent public static void pump(RenderFrameEvent.Pre event) {
        for (var output : WINDOWS.toArray(WindowOutput[]::new)) {
            try {
                if (output.display.closeRequested() || output.sourceClosed()) output.close();
                else {
                    output.refreshDemand();
                    if (output instanceof WindowCamera window && window.picking != null) window.picking.dispatch();
                }
            } catch (Exception failure) { LogUtils.getLogger().error("Camera preview event failed", failure); }
        }
    }
    @SubscribeEvent public static void highlight(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
                || event.getCamera() != MinecraftWorldViews.currentCamera()) return;
        for (var output : WINDOWS) {
            if (output instanceof WindowCamera window && window.picking != null
                    && window.viewId().equals(MinecraftWorldViews.currentViewId())) {
                window.picking.highlight(event);
                return;
            }
        }
    }
    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        for (var output : WINDOWS.toArray(WindowOutput[]::new)) {
            try { output.close(); } catch (Exception failure) { LogUtils.getLogger().error("Cannot release preview window", failure); }
        }
    }
    public static class WindowOutput implements AutoCloseable {
        protected final FramePreviewWindow display;
        protected AutoCloseable source;
        private boolean closed;
        private boolean enabled = true;
        private boolean receiving = true;

        public void setOutputEnabled(boolean enabled) {
            RenderSystem.assertOnRenderThread();
            if (closed) throw new IllegalStateException("Window closed");
            this.enabled = enabled;
            refreshDemand();
        }

        private void refreshDemand() {
            boolean needed = enabled && display.needsFrame();
            if (needed == receiving) return;
            if (source instanceof CameraHandle camera) camera.setOutputEnabled(needed);
            else if (source instanceof FrameOutputRouter<?>.Registration output) output.setReceiving(needed);
            receiving = needed;
        }

        private WindowOutput(FramePreviewWindow.Options options) {
            if (HeadlessClient.egl()) throw new IllegalStateException("Native preview windows require a display server; EGL headless exports through FBO consumers");
            long parent = Minecraft.getInstance().getWindow().getWindow();
            if (!net.neoforged.fml.loading.FMLConfig.getBoolConfigValue(net.neoforged.fml.loading.FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL))
                display = new FramePreviewWindow(parent, options, 3, 2);
            else display = new FramePreviewWindow(parent, options);
        }
        public long windowHandle() { RenderSystem.assertOnRenderThread(); return display.handle(); }
        public int[] framebufferSize() { RenderSystem.assertOnRenderThread(); return display.framebufferSize(); }
        public long presentedFrames() { RenderSystem.assertOnRenderThread(); return display.presentations(); }
        public boolean isClosed() { RenderSystem.assertOnRenderThread(); return closed; }
        public void resize(int width, int height) { RenderSystem.assertOnRenderThread(); display.resize(width, height); }
        public void requestClose() { RenderSystem.assertOnRenderThread(); display.requestClose(); }
        protected boolean sourceClosed() {
            return source instanceof FrameOutputRouter<?>.Registration output && output.isClosed();
        }
        @Override public void close() throws Exception {
            RenderSystem.assertOnRenderThread();
            if (closed) return; closed = true; WINDOWS.remove(this);
            try { if (source != null) source.close(); } finally { display.close(); }
        }
    }
    public static final class WindowCamera extends WindowOutput implements CameraHandle {
        private CameraHandle camera;
        private WindowGodViewInput picking;
        private WindowCamera(FramePreviewWindow.Options options) { super(options); }
        CameraHandle delegate() { return camera; }

        /**
         * Installs this preview's GodView input adapter on the render thread. A mouse press
         * queries the view and queues an event outside GLFW dispatch. Block hits get a brief outline.
         *
         * @throws IllegalStateException if the preview is closed or has another native mouse callback
         */
        public void enableGodViewPicking() {
            RenderSystem.assertOnRenderThread();
            if (isClosed()) throw new IllegalStateException("Preview closed");
            if (picking == null) picking = new WindowGodViewInput(this);
        }

        /**
         * Detaches this preview's GodView input adapter on the render thread, if installed.
         * This does not close the preview or disable explicit queries.
         */
        public void disableGodViewPicking() {
            RenderSystem.assertOnRenderThread();
            if (picking != null) { picking.close(); picking = null; }
        }

        @Override public void close() throws Exception {
            disableGodViewPicking();
            super.close();
        }

        /**
         * Queries the hovered preview on the render thread in logical GLFW window units,
         * not framebuffer pixels. Works even when event forwarding is disabled and posts no event.
         *
         * @return a pick result for a usable ray, including a MISS, or empty for a closed,
         *         unhovered or unavailable preview
         */
        public Optional<GodViewPickResult> pickUnderCursor() {
            RenderSystem.assertOnRenderThread();
            if (isClosed()) return Optional.empty();
            long handle = windowHandle();
            if (GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_HOVERED) == GLFW.GLFW_FALSE)
                return Optional.empty();
            double[] x = new double[1], y = new double[1];
            int[] width = new int[1], height = new int[1];
            GLFW.glfwGetCursorPos(handle, x, y);
            GLFW.glfwGetWindowSize(handle, width, height);
            return MinecraftCameras.pick(this, x[0], y[0], width[0], height[0]);
        }

        private WorldCameraView windowPose(WorldCameraView pose) {
            var size = framebufferSize();
            return new WorldCameraView(pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch(), pose.roll(), pose.verticalFov(),
                    size[0] > 0 ? size[0] : pose.width(), size[1] > 0 ? size[1] : pose.height());
        }
        @Override protected boolean sourceClosed() { return camera.state() == CameraState.CLOSED || camera.state() == CameraState.FAILED; }
        public String viewId() { return camera.viewId(); }
        public CameraType type() { return camera.type(); }
        public CameraState state() { return camera.state(); }
        public Optional<Throwable> failure() { return camera.failure(); }
        public WorldCameraView pose() { return windowPose(camera.pose()); }
        public CameraAnimationPlayer animation() { return camera.animation(); }
        public Optional<CameraRenderSettings> renderSettings() { return camera.renderSettings(); }
        public void updateRenderSettings(CameraRenderSettings settings) { camera.updateRenderSettings(settings); }
        public void setRenderFilter(CameraRenderFilter filter) { MinecraftCameras.setRenderFilter(camera, filter); }
        public void setProjection(CameraProjection projection) {
            java.util.Objects.requireNonNull(projection, "projection");
            updatePose(projection.apply(pose()));
        }
        public void updatePose(Supplier<WorldCameraView> pose) {
            java.util.Objects.requireNonNull(pose, "pose");
            camera.updatePose(() -> windowPose(pose.get()));
        }
        public void pause() { camera.pause(); }
        public void resume() { camera.resume(); }
    }
}
