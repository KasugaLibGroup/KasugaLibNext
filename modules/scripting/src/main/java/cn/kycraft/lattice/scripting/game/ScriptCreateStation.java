package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public final class ScriptCreateStation implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final BlockPos pos;

    ScriptCreateStation(ScriptGame game, ResourceLocation dimension, BlockPos pos) {
        this.game = game;
        this.dimension = dimension;
        this.pos = pos;
    }

    @Api public ScriptBlock block() { return game.blocks().at(dimension.toString(), pos.getX(), pos.getY(), pos.getZ()); }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> game.create().provider().station(level(), pos));
    }

    @Api public void rename(String name, ScriptFunction done) throws ScriptException {
        if (name.isBlank() || name.length() > 128) throw new IllegalArgumentException("Expected a station name of up to 128 characters");
        game.call(done, () -> game.create().provider().renameStation(level(), pos, name));
    }

    @Api public void assemblyMode(boolean enabled, ScriptFunction done) throws ScriptException {
        assemblyMode(enabled, "", done);
    }

    @Api public void assemblyMode(boolean enabled, String player, ScriptFunction done) throws ScriptException {
        UUID actor = player.isEmpty() ? null : UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            return game.create().provider().stationAssemblyMode(level, pos, enabled, player(level, actor));
        });
    }

    @Api public void assemble(String player, ScriptFunction done) throws ScriptException {
        UUID actor = UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            UUID result = game.create().provider().assembleTrain(level, pos, player(level, actor));
            return result == null ? null : result.toString();
        });
    }

    @Api public void disassemble(ScriptFunction done) throws ScriptException { disassemble("", done); }

    @Api public void disassemble(String player, ScriptFunction done) throws ScriptException {
        UUID actor = player.isEmpty() ? null : UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            return game.create().provider().disassembleTrain(level, pos, player(level, actor));
        });
    }

    private ServerLevel level() {
        ServerLevel level = game.runtime.level(dimension);
        ScriptGameRuntime.requireLoaded(level, pos);
        return level;
    }

    private @Nullable ServerPlayer player(ServerLevel level, @Nullable UUID actor) {
        if (actor == null) return null;
        ServerPlayer player = game.runtime.player(actor);
        if (player.level() != level) throw new IllegalArgumentException("The player must be in the station dimension");
        return player;
    }
}
