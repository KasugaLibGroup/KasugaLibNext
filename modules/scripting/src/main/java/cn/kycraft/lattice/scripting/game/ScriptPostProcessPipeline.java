package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.List;

public final class ScriptPostProcessPipeline extends ScriptRenderPipeline {
    public interface Passes extends Pipeline {
        void setUniform(String output, String name, double[] values);
        List<Double> uniform(String output, String name);
    }

    private final ScriptGame game;
    private final Passes passes;

    ScriptPostProcessPipeline(ScriptGame game, Passes passes) {
        super(game, passes);
        this.game = game;
        this.passes = passes;
    }

    @Api public void setUniform(String output, String name, ScriptValue value, ScriptFunction done) throws ScriptException {
        double[] values = uniformValues(GameData.json(value, 1024));
        game.call(done, () -> {
            if (isClosed()) return false;
            passes.setUniform(output, name, values);
            return true;
        });
    }

    @Api public void uniform(String output, String name, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) throw new IllegalStateException("Post-process pipeline is closed");
            return passes.uniform(output, name);
        });
    }
}
