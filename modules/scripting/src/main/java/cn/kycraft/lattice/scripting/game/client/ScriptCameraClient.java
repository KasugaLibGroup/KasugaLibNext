package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.OutputFrame;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationPlayer;
import cn.kycraft.lattice.rendering.output.camera.CameraFollowSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import cn.kycraft.lattice.rendering.output.camera.CameraProjection;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraState;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;
import cn.kycraft.lattice.rendering.output.gl.FramePreviewWindow;
import cn.kycraft.lattice.rendering.output.mc.MinecraftCameras;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.rendering.output.mc.MinecraftFrameWindows;
import cn.kycraft.lattice.scripting.game.ScriptCamera;
import cn.kycraft.lattice.scripting.game.ScriptCameraWindow;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class ScriptCameraClient {
    private static final int MAX_CAPTURE_PIXELS = 4_194_304;
    private static final FrameReadbackBudget READBACK_BUDGET = new FrameReadbackBudget();
    private static final List<Sample> FRAME_SAMPLES = new ArrayList<>();
    private static long sampleSequence;

    private ScriptCameraClient() {}

    public static ScriptCamera.View player() {
        Camera view = new Camera(ScriptGameClient.level());
        view.handle = MinecraftCameras.createPlayer(view::frame);
        return view;
    }

    public static ScriptCamera.View free(WorldCameraView pose, CameraRenderSettings settings) {
        Camera view = new Camera(ScriptGameClient.level());
        view.handle = MinecraftCameras.createFree(id(), pose, settings, view::frame);
        return view;
    }

    public static ScriptCamera.View follow(UUID id, CameraProjection projection, CameraRenderSettings settings) {
        ClientLevel level = ScriptGameClient.level();
        Entity entity = ScriptGameClient.findEntity(level, id);
        Camera view = new Camera(level);
        view.handle = MinecraftCameras.createFixed(id(), entity, projection, settings, view::frame);
        return view;
    }

    private static String id() { return Lattice.MODID + ":script_camera/" + UUID.randomUUID(); }

    private static Map<String, Object> snapshot(OutputFrame<FrameTexture> output) {
        if ((long) output.width() * output.height() > MAX_CAPTURE_PIXELS) {
            throw new IllegalArgumentException("Camera capture exceeds the pixel limit");
        }
        String rgba = Base64.getEncoder().encodeToString(RgbaReadback.copy(output.resource()));
        return Map.of("width", output.width(), "height", output.height(), "frame", (double) output.frameNumber(),
                "rgbaBase64", rgba);
    }

    /** Called after the main view has published, while this frame's textures are still valid. */
    public static void sampleCurrentFrame() {
        if (FRAME_SAMPLES.isEmpty()) return;
        try {
            Sample selected = null;
            for (Sample sample : FRAME_SAMPLES) {
                if (!sample.isCurrent()) continue;
                if (selected == null || sample.camera().lastSample < selected.camera().lastSample) selected = sample;
            }
            if (selected == null || !READBACK_BUDGET.tryAcquire(System.nanoTime(), selected.pixels())) return;
            selected.camera().lastSample = ++sampleSequence;
            selected.deliver();
        } finally {
            FRAME_SAMPLES.clear();
        }
    }

    private record Sample(Camera camera, OutputFrame<FrameTexture> output, List<Camera.Feed> feeds,
                          @Nullable Map<String, Object> captured) {
        private boolean isCurrent() {
            if (camera.frame != output.frameNumber() || camera.handle.state() != CameraState.READY) return false;
            for (Camera.Feed feed : feeds) if (!feed.closed && feed.ready.getAsBoolean()) return true;
            return false;
        }

        private int pixels() { return output.width() * output.height(); }

        private void deliver() {
            try {
                Map<String, Object> value = captured == null ? snapshot(output) : captured;
                for (Camera.Feed feed : feeds) {
                    if (!feed.closed && feed.ready.getAsBoolean()) feed.listener.accept(value);
                }
            } catch (RuntimeException failure) {
                for (Camera.Feed feed : feeds) feed.close();
            }
        }
    }

    private static final class Camera implements ScriptCamera.View {
        private final ClientLevel level;
        private CameraHandle handle;
        private long frame;
        private long lastSample;
        private long deadline;
        private BiConsumer<Map<String, Object>, String> pending;
        private final List<Feed> feeds = new ArrayList<>();

        private Camera(ClientLevel level) { this.level = level; }

        @Override public String id() { return handle.viewId(); }

        @Override public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel() && handle.state() != CameraState.CLOSED) close();
            CameraState state = handle.state();
            if (state == CameraState.CLOSED || state == CameraState.FAILED) {
                failCapture("Camera " + state.name().toLowerCase(Locale.ROOT));
                return true;
            }
            if (pending != null && System.nanoTime() - deadline >= 0) failCapture("Camera capture timed out");
            return false;
        }

        @Override public Map<String, Object> snapshot() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", id());
            result.put("type", handle.type().name().toLowerCase(Locale.ROOT));
            result.put("state", handle.state().name().toLowerCase(Locale.ROOT));
            result.put("frame", (double) frame);
            result.put("failure", handle.failure().map(Throwable::getMessage).orElse(null));
            WorldCameraView pose = null;
            if (!isClosed()) {
                try { pose = handle.pose(); }
                catch (IllegalStateException unavailable) { /* no follow target */ }
            }
            result.put("pose", pose == null ? null : Map.of("position", List.of(pose.x(), pose.y(), pose.z()),
                    "yaw", pose.yaw(), "pitch", pose.pitch(), "roll", pose.roll(),
                    "fov", pose.verticalFov(), "width", pose.width(), "height", pose.height()));
            return result;
        }

        @Override public void move(Vec3 position) { handle.moveTo(position.x, position.y, position.z); }
        @Override public void rotate(float yaw, float pitch, float roll) { handle.rotateTo(yaw, pitch, roll); }
        @Override public void projection(CameraProjection projection) { handle.setProjection(projection); }
        @Override public void offsets(CameraFollowSettings settings) { handle.updateFollowSettings(settings); }
        @Override public void renderSettings(CameraRenderSettings settings) { handle.updateRenderSettings(settings); }
        @Override public void filter(CameraRenderFilter filter) { MinecraftCameras.setRenderFilter(handle, filter); }
        @Override public CameraAnimationPlayer animation() { return handle.animation(); }

        @Override public ScriptCameraWindow.Window window(String title, int width, int height, FrameOutputMode mode) {
            MinecraftFrameWindows.WindowOutput output = MinecraftFrameWindows.open(id(), mode, new FramePreviewWindow.Options(title, width, height));
            return new ScriptCameraWindow.Window() {
                @Override public boolean isClosed() { return output.isClosed(); }
                @Override public int[] size() { return output.framebufferSize(); }
                @Override public long frames() { return output.presentedFrames(); }
                @Override public void resize(int width, int height) { output.resize(width, height); }
                @Override public void close() {
                    try { output.close(); }
                    catch (Exception failure) { throw new IllegalStateException("Could not close camera preview", failure); }
                }
            };
        }
        @Override public void paused(boolean pause) {
            if (pause) {
                handle.pause();
                failCapture("Camera paused");
            } else handle.resume();
        }

        @Override public void capture(BiConsumer<Map<String, Object>, String> completion) {
            if (handle.state() != CameraState.READY) throw new IllegalStateException("Camera is not ready");
            if (pending != null) throw new IllegalStateException("Camera already has a capture pending");
            pending = completion;
            deadline = System.nanoTime() + 10_000_000_000L;
        }

        @Override public ScriptCamera.FrameFeed subscribe(int interval, BooleanSupplier ready,
                                                          Consumer<Map<String, Object>> listener) {
            if (feeds.size() >= 4) throw new IllegalStateException("Camera already has four frame subscriptions");
            Feed feed = new Feed(interval, ready, listener);
            feeds.add(feed);
            return feed;
        }

        private void frame(OutputFrame<FrameTexture> output) {
            frame = output.frameNumber();
            Map<String, Object> captured = capturePending(output);
            if (feeds.isEmpty()) return;
            List<Feed> due = null;
            for (Feed feed : feeds) {
                if (frame % feed.interval != 0 || !feed.ready.getAsBoolean()) continue;
                if (due == null) due = new ArrayList<>();
                due.add(feed);
            }
            if (due == null) return;
            if ((long) output.width() * output.height() > MAX_CAPTURE_PIXELS) {
                for (Feed feed : due) feed.close();
                return;
            }
            FRAME_SAMPLES.add(new Sample(this, output, due, captured));
        }

        private @Nullable Map<String, Object> capturePending(OutputFrame<FrameTexture> output) {
            BiConsumer<Map<String, Object>, String> completion = pending;
            if (completion == null) return null;
            pending = null;
            Map<String, Object> value;
            try {
                value = ScriptCameraClient.snapshot(output);
            } catch (RuntimeException failure) {
                completion.accept(null, "Camera readback failed: " + failure.getMessage());
                return null;
            }
            completion.accept(value, null);
            return value;
        }

        private void failCapture(String reason) {
            BiConsumer<Map<String, Object>, String> completion = pending;
            pending = null;
            if (completion != null) completion.accept(null, reason);
        }

        @Override public void close() {
            failCapture("Camera closed");
            for (Feed feed : List.copyOf(feeds)) feed.close();
            try { handle.close(); }
            catch (Exception failure) { throw new IllegalStateException("Could not close script camera", failure); }
        }

        private final class Feed implements ScriptCamera.FrameFeed {
            private final int interval;
            private final BooleanSupplier ready;
            private final Consumer<Map<String, Object>> listener;
            private boolean closed;

            private Feed(int interval, BooleanSupplier ready, Consumer<Map<String, Object>> listener) {
                this.interval = interval;
                this.ready = ready;
                this.listener = listener;
            }

            @Override public boolean isClosed() { return closed; }
            @Override public void close() {
                closed = true;
                feeds.remove(this);
            }
        }
    }
}
