package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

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

    @Api public void connect(int x, int y, int z, String player, boolean extend, ScriptFunction done) throws ScriptException {
        BlockPos to = new BlockPos(x, y, z);
        UUID actor = UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = endpoints(to);
            ServerPlayer owner = game.runtime.player(actor);
            if (owner.level() != level) throw new IllegalArgumentException("The player must be in the track dimension");
            return game.create().provider().connectTrack(level, pos, to, owner, extend);
        });
    }

    @Api public void disconnect(int x, int y, int z, boolean drop, ScriptFunction done) throws ScriptException {
        BlockPos to = new BlockPos(x, y, z);
        game.call(done, () -> game.create().provider().disconnectTrack(endpoints(to), pos, to, drop));
    }

    private ServerLevel endpoints(BlockPos to) {
        ServerLevel level = game.runtime.level(dimension);
        ScriptGameRuntime.requireLoaded(level, pos);
        ScriptGameRuntime.requireLoaded(level, to);
        return level;
    }

    private void inspect(@Nullable Vec3 direction, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            ServerLevel level = game.runtime.level(dimension);
            ScriptGameRuntime.requireLoaded(level, pos);
            return game.create().provider().track(level, pos, direction);
        });
    }
}
