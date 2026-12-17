package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Provides script lookup and interaction for registered fluids. */
public final class ScriptFluids implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptFluid> handles = new GameHandles<>();

    ScriptFluids(ScriptGame game) { this.game = game; }

    @Api
    public ScriptFluid type(String id) {
        game.requireOwner();
        return handles.get(GameData.id(id), key -> new ScriptFluid(game, key));
    }

    @Api
    public List<String> types(String namespace, int limit) {
        game.requireOwner();
        if (limit < 1 || limit > 4096) throw new IllegalArgumentException("Fluid result limit must be 1–4096");
        return BuiltInRegistries.FLUID.keySet().stream().filter(id -> namespace.isEmpty() || namespace.equals(id.getNamespace()))
                .sorted().limit(limit).map(ResourceLocation::toString).toList();
    }
}
