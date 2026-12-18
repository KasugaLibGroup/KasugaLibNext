package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** Provides script menu registration and access to player menu state. */
public final class ScriptMenus implements ReusableScriptHandle {
    private static volatile ScriptMenuProvider provider;

    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptMenu> handles = new GameHandles<>();

    ScriptMenus(ScriptGame game) { this.game = game; }

    @Api public boolean available() {
        return available("ldlib");
    }

    @Api public boolean available(String backend) {
        game.requireOwner();
        ScriptMenuProvider current = provider();
        boolean supported = switch (backend) {
            case "vanilla" -> true;
            case "ldlib" -> current != null;
            case "compose" -> current != null && current.compositionAvailable();
            default -> throw new IllegalArgumentException("Unknown script menu backend " + backend);
        };
        return game.runtime.isServer() && supported;
    }

    @Api public ScriptMenu type(String name) {
        game.requireOwner();
        game.runtime.server();
        if (!game.contentOwner) throw new IllegalStateException("Menus belong to installed content packages");
        ResourceLocation id = ScriptContentKind.BLOCK.id(game.packageName, name);
        ScriptMenuDefinition definition = game.runtime.menu(id);
        if (definition == null) throw new IllegalArgumentException("Unknown script menu: " + id);
        return handles.get(id, key -> new ScriptMenu(game, key, definition));
    }

    /** Installs the native menu adapter during mod construction. */
    public static synchronized void installProvider(ScriptMenuProvider menuProvider) {
        if (provider != null) throw new IllegalStateException("A script menu provider is already installed");
        provider = Objects.requireNonNull(menuProvider);
    }

    static @Nullable ScriptMenuProvider provider() { return provider; }
}
