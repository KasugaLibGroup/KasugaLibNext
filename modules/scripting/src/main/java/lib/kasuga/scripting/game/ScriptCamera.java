package lib.kasuga.scripting.game;

import lib.kasuga.rendering.output.camera.CameraFollowSettings;
import lib.kasuga.rendering.output.camera.CameraProjection;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.game.client.ScriptCameraViewport;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class ScriptCamera implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface View {
        String id();
        boolean isClosed();
        Map<String, Object> snapshot();
        void move(Vec3 position);
        void rotate(float yaw, float pitch, float roll);
        void projection(CameraProjection projection);
        void offsets(CameraFollowSettings offsets);
        void paused(boolean paused);
        void capture(BiConsumer<Map<String, Object>, String> completion);
        FrameFeed subscribe(int interval, BooleanSupplier ready, Consumer<Map<String, Object>> listener);
        void close();
    }

    public interface FrameFeed {
        boolean isClosed();
        void close();
    }

    private final ScriptGame game;
    private final View view;

    ScriptCamera(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    @Api public String id() { return view.id(); }
    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, view::snapshot); }

    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        change(callback, () -> view.move(position));
    }

    @Api public void rotate(Number yaw, Number pitch, Number roll, ScriptFunction callback) throws ScriptException {
        float y = angle(yaw, 360), p = angle(pitch, 90), r = angle(roll, 360);
        change(callback, () -> view.rotate(y, p, r));
    }

    @Api public void projection(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraProjection projection = ScriptCameras.projection(options);
        options.finish();
        change(callback, () -> view.projection(projection));
    }

    @Api public void offsets(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraFollowSettings settings = new CameraFollowSettings(options.number("x", 0, -4096, 4096),
                options.number("y", 0, -4096, 4096), options.number("z", 0, -4096, 4096),
                options.number("yaw", 0, -360, 360), options.number("pitch", 0, -90, 90),
                options.number("roll", 0, -360, 360), options.flag("followRotation", true));
        options.finish();
        change(callback, () -> view.offsets(settings));
    }

    @Api public void paused(boolean paused, ScriptFunction callback) throws ScriptException {
        change(callback, () -> view.paused(paused));
    }

    @Api public void capture(ScriptFunction callback) throws ScriptException {
        game.schedule(callback, completion -> {
            requireOpen();
            view.capture(completion::complete);
        });
    }

    @Api public void watchFrames(int interval, ScriptFunction listener, ScriptFunction callback) throws ScriptException {
        if (interval < 1 || interval > 120) throw new IllegalArgumentException("Frame interval must be 1–120");
        ScriptGame.Callback frameListener = game.retain(listener);
        try {
            game.call(callback, () -> {
                try {
                    requireOpen();
                    ScriptFrameSubscription subscription = new ScriptFrameSubscription(game, this, interval, frameListener);
                    game.hostResources.add(subscription);
                    return subscription;
                } catch (RuntimeException failure) {
                    game.queueOnOwner(frameListener::close);
                    throw failure;
                }
            });
        } catch (ScriptException | RuntimeException failure) {
            frameListener.close();
            throw failure;
        }
    }

    @Api public void viewport(ScriptValue layout, ScriptFunction callback) throws ScriptException {
        ScriptViewport.Layout definition = ScriptViewport.Layout.parse(layout);
        game.call(callback, () -> {
            requireOpen();
            ScriptViewport viewport = new ScriptViewport(game, this, ScriptCameraViewport.open(id(), definition));
            game.hostResources.add(viewport);
            return viewport;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }

    FrameFeed subscribe(int interval, BooleanSupplier ready, Consumer<Map<String, Object>> listener) {
        return view.subscribe(interval, ready, listener);
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            action.run();
            return true;
        });
    }

    private void requireOpen() {
        if (isClosed()) throw new IllegalStateException("Camera is closed");
    }

    private static float angle(Number source, float limit) {
        double angle = GameData.coordinate(source);
        if (Math.abs(angle) > limit) throw new IllegalArgumentException("Camera angle is out of range");
        return (float) angle;
    }
}
