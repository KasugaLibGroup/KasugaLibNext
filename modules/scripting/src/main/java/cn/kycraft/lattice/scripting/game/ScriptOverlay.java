package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

public final class ScriptOverlay implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface View {
        boolean isClosed();
        void prompt(Vec3 pos, String key, String label);
        void track(String title, String artist, String album, float duration);
        void progress(float seconds, boolean visible);
        void fade(float seconds);
        void close();
    }

    private final ScriptGame game;
    private final View view;

    ScriptOverlay(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    @Api public void prompt(Number x, Number y, Number z, String key, String label, ScriptFunction callback)
            throws ScriptException {
        Vec3 pos = GameData.vector(x, y, z);
        if (key.length() > 12 || label.length() > 96) throw new IllegalArgumentException("Prompt text is too long");
        change(callback, () -> view.prompt(pos, key, label));
    }

    @Api public void track(String title, String artist, String album, Number duration, ScriptFunction callback)
            throws ScriptException {
        float length = ScriptPhysicsWorld.positive(duration, 86_400, "Track duration");
        if (title.length() > 96 || artist.length() > 96 || album.length() > 96) throw new IllegalArgumentException("Track text is too long");
        change(callback, () -> view.track(title, artist, album, length));
    }

    @Api public void progress(Number value, boolean visible, ScriptFunction callback) throws ScriptException {
        float seconds = (float) GameData.coordinate(value);
        if (seconds < 0 || seconds > 86_400) throw new IllegalArgumentException("Invalid track progress");
        change(callback, () -> view.progress(seconds, visible));
    }

    @Api public void fadeFromBlack(Number duration, ScriptFunction callback) throws ScriptException {
        float seconds = ScriptPhysicsWorld.positive(duration, 60, "Fade duration");
        change(callback, () -> view.fade(seconds));
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            action.run();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }
}
