package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Provides script access to dimensions, loaded worlds, and world-level operations. */
public final class ScriptWorlds implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptWorld> handles = new GameHandles<>();

    ScriptWorlds(ScriptGame game) { this.game = game; }

    @Api
    public ScriptWorld get(String dimension) {
        game.requireOwner();
        game.runtime.server();
        return handles.get(GameData.id(dimension), id -> new ScriptWorld(game, id));
    }

    @Api
    public void list(ScriptFunction callback) throws ScriptException {
        MinecraftServer server = game.runtime.server();
        game.call(callback, () -> snapshots(server));
    }

    @Api
    public void load(String dimension, ScriptFunction callback) throws ScriptException {
        ScriptWorld world = get(dimension);
        ResourceKey<Level> key = key(dimension);
        change(callback, () -> {
            ScriptDimensionLifecycle.load(game.runtime, key);
            return world;
        });
    }

    @Api
    public void unload(String dimension, ScriptFunction callback) throws ScriptException {
        ResourceKey<Level> key = key(dimension);
        change(callback, () -> ScriptDimensionLifecycle.unload(game.runtime, key));
    }

    private void change(ScriptFunction callback, Supplier<?> action) throws ScriptException {
        game.runtime.server();
        game.schedule(callback, result -> game.runtime.deferWorldChange(() -> {
            if (!game.isReady()) return;
            try {
                result.complete(action.get(), null);
            } catch (RuntimeException failure) {
                result.fail(failure);
            }
        }));
    }

    private static ResourceKey<Level> key(String dimension) {
        return ResourceKey.create(Registries.DIMENSION, GameData.id(dimension));
    }

    static List<Map<String, Object>> snapshots(MinecraftServer server) {
        List<ServerLevel> levels = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) levels.add(level);
        levels.sort(Comparator.comparing(level -> level.dimension().location()));
        List<Map<String, Object>> worlds = new ArrayList<>(levels.size());
        for (ServerLevel level : levels) worlds.add(ScriptWorld.snapshot(level));
        return worlds;
    }
}
