package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Address of a live server inventory, resolved afresh for each operation. */
public final class ScriptInventory implements ReusableScriptHandle {
    sealed interface Address permits PlayerAddress, BlockAddress, EntityAddress {}
    record PlayerAddress(UUID player) implements Address {}
    record BlockAddress(ResourceLocation dimension, BlockPos pos, @Nullable Direction side) implements Address {}
    record EntityAddress(ResourceLocation dimension, UUID uuid, @Nullable Direction side) implements Address {}

    record Access(IItemHandler handler, @Nullable Container nativeContainer, boolean sided) {
        static Access nativeInventory(Container container) {
            return new Access(new InvWrapper(container), container, false);
        }

        @Nullable
        static Access capability(@Nullable IItemHandler handler, boolean sided) {
            return handler == null ? null : new Access(handler, null, sided);
        }

        boolean canReplace() { return !sided && handler instanceof IItemHandlerModifiable; }
    }

    final ScriptGame game;
    final Address address;

    ScriptInventory(ScriptGame game, Address address) {
        this.game = game;
        this.address = address;
    }

    @Api
    public String kind() {
        return switch (address) {
            case PlayerAddress ignored -> "player";
            case BlockAddress ignored -> "block";
            case EntityAddress ignored -> "entity";
        };
    }

    @Api
    public @Nullable String player() {
        return address instanceof PlayerAddress player ? player.player().toString() : null;
    }

    @Api
    public ScriptItemSlot slot(int index) { return game.items().slot(this, index); }

    @Api
    public void exists(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> find() != null);
    }

    @Api
    public void size(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> access().handler().getSlots());
    }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            IItemHandler handler = access().handler();
            List<Map<String, Object>> slots = new ArrayList<>(handler.getSlots());
            for (int index = 0; index < handler.getSlots(); index++) {
                slots.add(slotSnapshot(index, handler.getStackInSlot(index)));
            }
            return slots;
        });
    }

    @Api
    public void open(String player, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(player);
        if (!(address instanceof BlockAddress block) || block.side() != null) {
            throw new IllegalArgumentException("Opening a menu requires an unsided block inventory");
        }
        game.call(callback, () -> {
            ServerPlayer viewer = game.runtime.player(id);
            ServerLevel level = game.runtime.level(block.dimension());
            ScriptGameRuntime.requireLoaded(level, block.pos());
            if (viewer.serverLevel() != level || !viewer.canInteractWithBlock(block.pos(), Container.DEFAULT_DISTANCE_BUFFER)
                    || !level.mayInteract(viewer, block.pos())) {
                throw new IllegalStateException("Player cannot use the block menu");
            }
            MenuProvider menu = level.getBlockState(block.pos()).getMenuProvider(level, block.pos());
            if (menu == null || findBlock(level, block) == null) throw new IllegalStateException("Block has no inventory menu");
            return viewer.openMenu(menu).orElse(0) != 0;
        });
    }

    Access access() {
        Access access = find();
        if (access == null) throw new IllegalStateException("No " + kind() + " inventory at this address");
        return access;
    }

    private @Nullable Access find() {
        return switch (address) {
            case PlayerAddress player -> Access.nativeInventory(game.runtime.player(player.player()).getInventory());
            case BlockAddress block -> {
                ServerLevel level = game.runtime.level(block.dimension());
                ScriptGameRuntime.requireLoaded(level, block.pos());
                yield findBlock(level, block);
            }
            case EntityAddress entity -> findEntity(entity);
        };
    }

    private static @Nullable Access findBlock(ServerLevel level, BlockAddress block) {
        BlockEntity tile = level.getBlockEntity(block.pos());
        if (block.side() == null && tile instanceof Container container) return Access.nativeInventory(container);
        return Access.capability(level.getCapability(Capabilities.ItemHandler.BLOCK, block.pos(), block.side()), block.side() != null);
    }

    private @Nullable Access findEntity(EntityAddress address) {
        Entity entity = game.runtime.level(address.dimension()).getEntity(address.uuid());
        if (entity == null || entity.isRemoved()) throw new IllegalStateException("Entity is not loaded: " + address.uuid());
        if (address.side() != null) {
            return Access.capability(entity.getCapability(Capabilities.ItemHandler.ENTITY_AUTOMATION, address.side()), true);
        }
        if (entity instanceof Player player) return Access.nativeInventory(player.getInventory());
        if (entity instanceof Container container) return Access.nativeInventory(container);
        return Access.capability(entity.getCapability(Capabilities.ItemHandler.ENTITY), false);
    }

    static Map<String, Object> slotSnapshot(int index, ItemStack item) {
        Map<String, Object> snapshot = new LinkedHashMap<>(ScriptItem.snapshot(item));
        snapshot.put("slot", index);
        return snapshot;
    }
}
