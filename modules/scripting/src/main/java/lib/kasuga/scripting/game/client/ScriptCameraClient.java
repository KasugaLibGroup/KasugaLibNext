package lib.kasuga.scripting.game.client;

import lib.kasuga.KasugaLib;
import lib.kasuga.rendering.output.FrameTexture;
import lib.kasuga.rendering.output.OutputFrame;
import lib.kasuga.rendering.output.WorldCameraView;
import lib.kasuga.rendering.output.camera.CameraFollowSettings;
import lib.kasuga.rendering.output.camera.CameraHandle;
import lib.kasuga.rendering.output.camera.CameraProjection;
import lib.kasuga.rendering.output.camera.CameraRenderSettings;
import lib.kasuga.rendering.output.camera.CameraState;
import lib.kasuga.rendering.output.gl.RgbaReadback;
import lib.kasuga.rendering.output.mc.MinecraftCameras;
import lib.kasuga.scripting.game.ScriptCamera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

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

    private static String id() { return KasugaLib.MODID + ":script_camera/" + UUID.randomUUID(); }

    private static Map<String, Object> snapshot(OutputFrame<FrameTexture> output) {
        if ((long) output.width() * output.height() > 4_194_304) {
            throw new IllegalArgumentException("Camera capture exceeds the pixel limit");
        }
        String rgba = Base64.getEncoder().encodeToString(RgbaReadback.copy(output.resource()));
        return Map.of("width", output.width(), "height", output.height(), "frame", (double) output.frameNumber(),
                "rgbaBase64", rgba);
    }

    private static final class Camera implements ScriptCamera.View {
        private final ClientLevel level;
        private CameraHandle handle;
        private long frame;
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
            BiConsumer<Map<String, Object>, String> completion = pending;
            pending = null;
            List<Feed> due = new ArrayList<>();
            for (Feed feed : feeds) {
                if (frame % feed.interval == 0 && feed.ready.getAsBoolean()) due.add(feed);
            }
            if (completion == null && due.isEmpty()) return;
            try {
                Map<String, Object> snapshot = ScriptCameraClient.snapshot(output);
                if (completion != null) completion.accept(snapshot, null);
                for (Feed feed : due) feed.listener.accept(snapshot);
            } catch (RuntimeException failure) {
                if (completion != null) completion.accept(null, "Camera readback failed: " + failure.getMessage());
                for (Feed feed : due) feed.close();
            }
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
