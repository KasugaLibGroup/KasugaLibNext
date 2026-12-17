package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Provides script lookup and application of registered status effects. */
public final class ScriptEffects implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptEffect> handles = new GameHandles<>();

    ScriptEffects(ScriptGame game) { this.game = game; }

    @Api
    public ScriptEffect type(String id) {
        game.requireOwner();
        return handles.get(GameData.id(id), key -> new ScriptEffect(game, key));
    }

    @Api
    public void list(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            List<Map<String, Object>> effects = new ArrayList<>();
            for (Map.Entry<ResourceKey<MobEffect>, MobEffect> effect : BuiltInRegistries.MOB_EFFECT.entrySet()) {
                effects.add(ScriptEffect.snapshot(effect.getKey().location(), effect.getValue()));
            }
            return effects;
        });
    }

    @Api
    public int behavior(String id, String hook, ScriptFunction callback) throws ScriptException {
        return game.behavior(ScriptContentKind.EFFECT, id, hook, callback);
    }
}
