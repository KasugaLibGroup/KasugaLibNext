package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class ScriptCreateTrack implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final BlockPos pos;

    ScriptCreateTrack(ScriptGame game, ResourceLocation dimension, BlockPos pos) {
        this.game = game;
        this.dimension = dimension;
        this.pos = pos;
    }

    @Api public ScriptBlock block() { return game.blocks().at(dimension.toString(), pos.getX(), pos.getY(), pos.getZ()); }

    @Api public void get(ScriptFunction done) throws ScriptException {
        inspect(null, done);
    }

    @Api public void align(Number dx, Number dy, Number dz, ScriptFunction done) throws ScriptException {
        Vec3 direction = GameData.vector(dx, dy, dz);
        double length = direction.length();
        if (!Double.isFinite(length) || length < 1e-6) throw new IllegalArgumentException("Expected a nonzero look direction");
        inspect(direction.scale(1 / length), done);
    }

    private void inspect(@Nullable Vec3 direction, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            ServerLevel level = game.runtime.level(dimension);
            ScriptGameRuntime.requireLoaded(level, pos);
            return game.create().provider().track(level, pos, direction);
        });
    }
}
