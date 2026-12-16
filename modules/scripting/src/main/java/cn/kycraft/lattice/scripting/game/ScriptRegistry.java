package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public final class ScriptRegistry implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;
    private final GameHandles<ResourceLocation, ScriptRegistryEntry> entries = new GameHandles<>();

    ScriptRegistry(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api public ScriptRegistryEntry entry(String id) {
        game.requireOwner();
        return entries.get(GameData.id(id), key -> new ScriptRegistryEntry(game, this, key));
    }

    @Api public void entries(String namespace, int limit, ScriptFunction done) throws ScriptException {
        ScriptGameplayData.checkLimit(limit);
        game.call(done, () -> {
            List<ResourceLocation> keys = new ArrayList<>(nativeRegistry().keySet());
            keys.sort(ResourceLocation::compareTo);
            List<String> result = new ArrayList<>();
            for (ResourceLocation key : keys) {
                if (namespace.isEmpty() || key.getNamespace().equals(namespace)) result.add(key.toString());
                if (result.size() == limit) break;
            }
            return List.copyOf(result);
        });
    }

    Registry<ScriptRegistryEntry.Value> nativeRegistry() {
        return game.runtime.scriptRegistry(id);
    }
}
