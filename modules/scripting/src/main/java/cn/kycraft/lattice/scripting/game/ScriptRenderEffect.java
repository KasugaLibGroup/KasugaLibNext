package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

public final class ScriptRenderEffect implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface Effect {
        boolean isClosed();
        Map<String, Object> snapshot();
        void move(Vec3 position);
        void close();
    }

    private final ScriptGame game;
    private final Effect effect;

    ScriptRenderEffect(ScriptGame game, Effect effect) {
        this.game = game;
        this.effect = effect;
    }

    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, effect::snapshot); }

    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            effect.move(position);
            return true;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return effect.isClosed(); }
    @Override public void close() { effect.close(); }
}
