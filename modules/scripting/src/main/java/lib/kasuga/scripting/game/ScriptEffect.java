package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;

import java.util.Locale;
import java.util.Map;

public final class ScriptEffect implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptEffect(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> snapshot(id, resolve(id).value()));
    }

    static Holder<MobEffect> resolve(ResourceLocation id) {
        return BuiltInRegistries.MOB_EFFECT.getHolder(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown status effect: " + id));
    }

    static Map<String, Object> snapshot(ResourceLocation id, MobEffect effect) {
        return Map.of("id", id.toString(), "category", effect.getCategory().name().toLowerCase(Locale.ROOT),
                "color", effect.getColor() & 0xffffff, "instantaneous", effect.isInstantenous());
    }
}
