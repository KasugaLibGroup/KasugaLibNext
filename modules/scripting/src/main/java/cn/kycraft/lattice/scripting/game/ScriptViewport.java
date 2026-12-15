package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.Map;

public final class ScriptViewport implements ReusableScriptHandle, ScriptHostResources.Resource {
    public record Layout(double x, double y, double width, double height, int order) {
        static Layout parse(ScriptValue definition) throws ScriptException {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
            Layout layout = new Layout(options.numberInRange("x", 0, 0, 1), options.numberInRange("y", 0, 0, 1),
                    options.numberInRange("width", .5D, .01D, 1), options.numberInRange("height", .5D, .01D, 1),
                    options.integer("order", 0, -128, 128));
            if (layout.x + layout.width > 1 || layout.y + layout.height > 1) {
                throw new IllegalArgumentException("Viewport must fit inside the screen");
            }
            options.finish();
            return layout;
        }
    }

    public interface Display {
        Layout layout();
        void layout(Layout layout);
        void close();
    }

    private final ScriptGame game;
    private final ScriptCamera camera;
    private final Display view;
    private boolean closed;

    ScriptViewport(ScriptGame game, ScriptCamera camera, Display view) {
        this.game = game;
        this.camera = camera;
        this.view = view;
    }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            Layout layout = view.layout();
            return Map.of("camera", camera.id(), "x", layout.x, "y", layout.y, "width", layout.width,
                    "height", layout.height, "order", layout.order, "closed", isClosed());
        });
    }

    @Api public void layout(ScriptValue definition, ScriptFunction done) throws ScriptException {
        Layout layout = Layout.parse(definition);
        game.call(done, () -> {
            if (isClosed()) return false;
            view.layout(layout);
            return true;
        });
    }

    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() {
        if (!closed && camera.isClosed()) close();
        return closed;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        view.close();
    }
}
