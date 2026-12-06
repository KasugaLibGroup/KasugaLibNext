package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class ScriptMenu implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;
    private final ScriptMenuDefinition definition;

    ScriptMenu(ScriptGame game, ResourceLocation id, ScriptMenuDefinition definition) {
        this.game = game;
        this.id = id;
        this.definition = definition;
    }

    @Api public String id() { return id.toString(); }

    @Api public void open(String player, ScriptFunction done) throws ScriptException {
        open(player, null, done);
    }

    @Api public void open(String player, @Nullable ScriptInventory inventory, ScriptFunction done) throws ScriptException {
        UUID viewer = UUID.fromString(player);
        if ((inventory == null) != (definition.storageSize() == 0)) {
            throw new IllegalArgumentException("Supply an unsided block inventory when the menu declares storage slots");
        }
        if (inventory != null && (inventory.game != game || !(inventory.address instanceof ScriptInventory.BlockAddress block)
                || block.side() != null)) {
            throw new IllegalArgumentException("Menu storage must be an unsided block inventory from this package");
        }
        game.call(done, () -> open(game.runtime.player(viewer), inventory));
    }

    @Api public int onAction(ScriptFunction listener) throws ScriptException {
        return game.events().register("menu.action", id.toString(), false, listener);
    }

    private @Nullable Integer open(ServerPlayer player, @Nullable ScriptInventory inventory) {
        ScriptMenuProvider provider = ScriptMenus.provider();
        if (provider == null || !provider.supports(player)) {
            throw new IllegalStateException("Script menus require the LDLib2 adapter on both ends");
        }
        Container storage = inventory == null ? null : inventory.access().nativeContainer();
        if (inventory != null && (storage == null || storage.getContainerSize() < definition.storageSize())) {
            throw new IllegalArgumentException("Menu storage does not provide the declared container slots");
        }
        ServerLevel level = player.serverLevel();
        BooleanSupplier valid = () -> {
            if (!game.isReady() || player.isRemoved() || player.serverLevel() != level) return false;
            if (inventory == null) return true;
            ScriptInventory.BlockAddress block = (ScriptInventory.BlockAddress) inventory.address;
            return level.dimension().location().equals(block.dimension())
                    && level.hasChunkAt(block.pos()) && level.getBlockEntity(block.pos()) == storage
                    && player.canInteractWithBlock(block.pos(), Container.DEFAULT_DISTANCE_BUFFER)
                    && level.mayInteract(player, block.pos()) && storage.stillValid(player);
        };
        if (!valid.getAsBoolean()) throw new IllegalStateException("Player cannot use this menu");
        int containerId = provider.open(player, definition, storage, valid, (window, action) -> {
            if (!valid.getAsBoolean() || player.containerMenu.containerId != window) return;
            game.events().dispatch("menu.action", id.toString(), Map.of("event", "menu.action",
                    "id", id.toString(), "action", action, "player", player.getStringUUID(), "menu", window));
        });
        if (containerId == 0) return null;
        AbstractContainerMenu open = player.containerMenu;
        game.hostResources.add(new ScriptHostResources.Resource() {
            @Override public boolean isClosed() { return player.isRemoved() || player.containerMenu != open; }
            @Override public void close() {
                if (!isClosed()) player.closeContainer();
            }
        });
        return containerId;
    }
}
