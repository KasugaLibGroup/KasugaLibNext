package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraProjection;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptCameraClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Creates and controls script cameras and their viewports. */
public final class ScriptCameras implements ReusableScriptHandle {
    private final ScriptGame game;
    private final Set<ScriptCamera> active = new HashSet<>();
    private ScriptCamera player;

    ScriptCameras(ScriptGame game) { this.game = game; }

    @Api public void player(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            game.runtime.requireClient();
            if (player == null || player.isClosed()) player = create(ScriptCameraClient::player);
            return player;
        });
    }

    @Api public void free(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        double x = options.numberInRange("x", 0, -30_000_000, 30_000_000);
        double y = options.numberInRange("y", 0, -30_000_000, 30_000_000);
        double z = options.numberInRange("z", 0, -30_000_000, 30_000_000);
        float yaw = options.number("yaw", 0, -360, 360);
        float pitch = options.number("pitch", 0, -90, 90);
        float roll = options.number("roll", 0, -360, 360);
        CameraProjection projection = projection(options);
        CameraRenderSettings settings = settings(options);
        CameraRenderFilter filter = ScriptCameraFilter.parse(options.values().remove("filter"));
        options.finish();
        WorldCameraView view = new WorldCameraView(x, y, z, yaw, pitch, roll, projection.verticalFov(),
                projection.width(), projection.height());
        create(callback, () -> ScriptCameraClient.free(view, settings), filter);
    }

    @Api public void follow(String entity, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(entity);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraProjection projection = projection(options);
        CameraRenderSettings settings = settings(options);
        CameraRenderFilter filter = ScriptCameraFilter.parse(options.values().remove("filter"));
        options.finish();
        create(callback, () -> ScriptCameraClient.follow(id, projection, settings), filter);
    }

    private void create(ScriptFunction callback, Supplier<ScriptCamera.View> factory, CameraRenderFilter filter) throws ScriptException {
        game.call(callback, () -> {
            game.runtime.requireClient();
            return create(() -> {
                ScriptCamera.View view = factory.get();
                try {
                    if (filter != CameraRenderFilter.ALL) view.filter(filter);
                    return view;
                } catch (RuntimeException failure) {
                    try { view.close(); }
                    catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
                    throw failure;
                }
            });
        });
    }

    private ScriptCamera create(Supplier<ScriptCamera.View> factory) {
        active.removeIf(ScriptCamera::isClosed);
        if (active.size() >= 4) throw new IllegalStateException("The script package already owns four cameras");
        ScriptCamera camera = new ScriptCamera(game, factory.get());
        game.hostResources.add(camera);
        active.add(camera);
        return camera;
    }

    static CameraProjection projection(ScriptContentDefinitions.Options options) {
        return new CameraProjection(options.number("fov", 60, 1, 179),
                options.integer("width", 320, 16, 1024), options.integer("height", 180, 16, 1024));
    }

    static CameraRenderSettings settings(ScriptContentDefinitions.Options options) {
        CameraRenderSettings.Quality quality = switch (options.string("quality", "fast")) {
            case "fast" -> CameraRenderSettings.Quality.FAST;
            case "fancy" -> CameraRenderSettings.Quality.FANCY;
            default -> throw new IllegalArgumentException("Unknown camera quality");
        };
        return new CameraRenderSettings(options.integer("distance", 4, 2, 16), quality,
                CameraRenderSettings.Shader.disabled(), java.util.List.of(), options.integer("mipmaps", 0, 0, 4),
                options.flag("ambientOcclusion", true));
    }
}
