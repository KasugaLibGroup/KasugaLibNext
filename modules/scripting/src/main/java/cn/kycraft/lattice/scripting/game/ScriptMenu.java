package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class ScriptMenu implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;
    private final ScriptMenuDefinition definition;
    private final Map<UUID, OpenMenu> viewers = new HashMap<>();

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

    @Api public int onInput(ScriptFunction listener) throws ScriptException {
        return game.events().register("menu.input", id.toString(), false, listener);
    }

    @Api public void setProgress(String player, int window, String id, Number value, ScriptFunction done) throws ScriptException {
        UUID viewer = UUID.fromString(player);
        double next = GameData.coordinate(value);
        if (next < 0 || next > 1) throw new IllegalArgumentException("Menu progress must be between 0 and 1");
        if (!definition.progress().containsKey(id)) throw new IllegalArgumentException("Unknown menu progress id: " + id);
        game.call(done, () -> {
            OpenMenu open = viewers.get(viewer);
            if (open == null || open.menu.containerId != window || open.isClosed() || !open.valid.getAsBoolean()) return false;
            open.progress.put(id, (float) next);
            return true;
        });
    }

    private @Nullable Integer open(ServerPlayer player, @Nullable ScriptInventory inventory) {
        ScriptMenuProvider provider = definition.backend() == ScriptMenuDefinition.Backend.VANILLA
                ? ScriptNativeMenu.provider(id) : ScriptMenus.provider();
        if (provider == null || !provider.supports(player, definition)) {
            throw new IllegalStateException("The selected menu backend is unavailable on this client");
        }
        Container storage = inventory == null ? null : inventory.access().nativeContainer();
        if (inventory != null && (storage == null || storage.getContainerSize() < definition.storageSize())) {
            throw new IllegalArgumentException("Menu storage does not provide the declared container slots");
        }
        ServerLevel level = player.serverLevel();
        BooleanSupplier valid = () -> invalidReason(player, level, inventory, storage) == null;
        String invalidReason = invalidReason(player, level, inventory, storage);
        if (invalidReason != null) throw new IllegalStateException(invalidReason);
        Map<String, Float> progress = new HashMap<>(definition.progress());
        int containerId = provider.open(player, definition, storage, valid, (window, action) -> {
            if (activeViewer(player, window) == null || !definition.actions().contains(action)) return;
            game.events().dispatch("menu.action", id.toString(), Map.of("event", "menu.action",
                    "id", id.toString(), "action", action, "player", player.getStringUUID(), "menu", window));
        }, progress::get, (window, input) -> {
            OpenMenu open = activeViewer(player, window);
            if (open == null) return;
            Object value = definition.inputValue(input);
            if (value == null || value.equals(open.inputs.put(input.id(), value))) return;
            game.events().dispatch("menu.input", id.toString(), Map.of("event", "menu.input", "id", id.toString(),
                    "player", player.getStringUUID(), "menu", window, "control", input.id(), "value", value));
        });
        if (containerId == 0) return null;
        AbstractContainerMenu open = player.containerMenu;
        OpenMenu resource = new OpenMenu(player, open, valid, progress);
        game.hostResources.add(resource);
        viewers.put(player.getUUID(), resource);
        return containerId;
    }

    private @Nullable OpenMenu activeViewer(ServerPlayer player, int window) {
        OpenMenu open = viewers.get(player.getUUID());
        if (open == null || open.player != player || open.menu.containerId != window || player.isSpectator()
                || open.isClosed() || !open.valid.getAsBoolean()) return null;
        return open;
    }

    private @Nullable String invalidReason(ServerPlayer player, ServerLevel level,
                                           @Nullable ScriptInventory inventory, @Nullable Container storage) {
        if (!game.isReady()) return "The script package is not ready";
        if (player.isRemoved()) return "The player has left the server";
        if (player.serverLevel() != level) return "The player changed dimensions";
        if (inventory == null) return null;
        ScriptInventory.BlockAddress block = (ScriptInventory.BlockAddress) inventory.address;
        if (!level.dimension().location().equals(block.dimension())) return "The menu inventory is in another dimension";
        if (!level.hasChunkAt(block.pos())) return "The menu inventory chunk is not loaded";
        if (level.getBlockEntity(block.pos()) != storage) return "The menu inventory block has changed";
        if (!player.canInteractWithBlock(block.pos(), Container.DEFAULT_DISTANCE_BUFFER)) return "The player is too far from the menu inventory";
        if (!level.mayInteract(player, block.pos())) return "The player cannot interact with the menu inventory";
        if (!storage.stillValid(player)) return "The menu inventory is no longer valid for the player";
        return null;
    }

    private final class OpenMenu implements ScriptHostResources.Resource {
        private final ServerPlayer player;
        private final AbstractContainerMenu menu;
        private final BooleanSupplier valid;
        private final Map<String, Float> progress;
        private final Map<String, Object> inputs = new HashMap<>();

        private OpenMenu(ServerPlayer player, AbstractContainerMenu menu, BooleanSupplier valid, Map<String, Float> progress) {
            this.player = player;
            this.menu = menu;
            this.valid = valid;
            this.progress = progress;
        }

        @Override public boolean isClosed() {
            if (!player.isRemoved() && player.containerMenu == menu) return false;
            viewers.remove(player.getUUID(), this);
            return true;
        }

        @Override public void close() {
            if (!isClosed()) player.closeContainer();
            viewers.remove(player.getUUID(), this);
        }
    }
}
