package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import java.util.Map;

public final class ScriptCameraWindow implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface Window {
        boolean isClosed();
        int[] size();
        long frames();
        void resize(int width, int height);
        void close();
    }

    private final ScriptGame game;
    private final ScriptCamera camera;
    private final Window window;

    ScriptCameraWindow(ScriptGame game, ScriptCamera camera, Window window) {
        this.game = game;
        this.camera = camera;
        this.window = window;
    }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            boolean closed = isClosed();
            int[] size = closed ? new int[2] : window.size();
            return Map.of("camera", camera.id(), "width", size[0], "height", size[1], "frames", (double) window.frames(), "closed", closed);
        });
    }

    @Api public void resize(int width, int height, ScriptFunction done) throws ScriptException {
        if (width < 64 || width > 2048 || height < 64 || height > 2048) throw new IllegalArgumentException("Invalid preview window size");
        game.call(done, () -> {
            if (isClosed()) return false;
            window.resize(width, height);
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
        if (!window.isClosed() && camera.isClosed()) close();
        return window.isClosed();
    }

    @Override public void close() { window.close(); }
}
