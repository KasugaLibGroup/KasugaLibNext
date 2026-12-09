package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;

public final class ScriptRegistryEntry implements ReusableScriptHandle {
    record Value(String json) {}

    private final ScriptGame game;
    private final ScriptRegistry registry;
    private final ResourceLocation id;

    ScriptRegistryEntry(ScriptGame game, ScriptRegistry registry, ResourceLocation id) {
        this.game = game;
        this.registry = registry;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }
    @Api public ScriptRegistry registry() { return registry; }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            Value value = registry.nativeRegistry().get(id);
            return value == null ? null : GameData.decode(value.json());
        });
    }
}
