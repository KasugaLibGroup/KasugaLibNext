package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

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

    static List<Map<String, Object>> snapshots(MinecraftServer server) {
        List<ServerLevel> levels = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) levels.add(level);
        levels.sort(Comparator.comparing(level -> level.dimension().location()));
        List<Map<String, Object>> worlds = new ArrayList<>(levels.size());
        for (ServerLevel level : levels) worlds.add(ScriptWorld.snapshot(level));
        return worlds;
    }
}
