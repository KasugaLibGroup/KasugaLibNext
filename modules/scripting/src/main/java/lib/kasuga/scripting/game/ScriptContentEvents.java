package lib.kasuga.scripting.game;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static lib.kasuga.scripting.game.ScriptContentKind.BLOCK;

/** Keeps committed lifecycle notifications while the world starts or switches script generations. */
final class ScriptContentEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_PENDING = 1024;
    private static final int DRAIN_PER_TICK = 64;

    private record Pending(ScriptContentKind kind, ResourceLocation id, String hook, Map<String, Object> data) {}
    private record Address(ServerLevel level, BlockPos pos) {}
    private record Removal(Address address, ResourceLocation id, BlockState previous, boolean moving,
                           @Nullable ScriptContentInventory inventory, @Nullable LevelChunk chunk) {}

    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    // Captured block placements settle on the server thread before the next tick.
    private final Map<Address, Removal> capturedRemovals = new LinkedHashMap<>();
    private final Set<ScriptContentInventory> changedInventories = Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile @Nullable ScriptGameRuntime runtime;
    private boolean reportedOverflow;

    synchronized void activate(ScriptGameRuntime runtime) { this.runtime = runtime; }

    synchronized void retire(ScriptGameRuntime runtime) {
        if (this.runtime == runtime) this.runtime = null;
    }

    void behavior(ScriptContentKind kind, ResourceLocation id, String hook, Supplier<Map<String, Object>> data) {
        ScriptGameRuntime active = runtime;
        if (active != null && active.listensContent(kind, id, hook)) active.dispatchContent(kind, id, hook, data.get());
    }

    boolean menuInput(ScriptContentInventory inventory, ChestMenu menu, ServerPlayer player, int slot, int button,
                      ClickType click, boolean before) {
        ScriptGameRuntime active = runtime;
        if (active == null || !(inventory.getBlockState().getBlock() instanceof ScriptContentBlock block)) return false;
        ResourceLocation id = block.scriptId();
        String hook = before ? "inventory_click" : "inventory_clicked";
        String event = before ? "menu.click" : "menu.clicked";
        boolean observeContent = active.listensContent(BLOCK, id, hook);
        boolean observeEvent = active.listens(event, id.toString());
        if (!observeContent && !observeEvent) return false;
        Map<String, Object> snapshot = ScriptBlock.snapshot(player.serverLevel().dimension().location(),
                inventory.getBlockPos(), inventory.getBlockState());
        snapshot.putAll(ScriptItems.menuSnapshot(player, menu));
        snapshot.put("slot", slot);
        snapshot.put("button", button);
        snapshot.put("click", click.name().toLowerCase(Locale.ROOT));
        ItemStack selected = slot >= 0 && slot < menu.slots.size() ? menu.getSlot(slot).getItem() : ItemStack.EMPTY;
        snapshot.put("slotItem", ScriptItem.snapshot(selected));
        snapshot.put("carried", ScriptItem.snapshot(menu.getCarried()));
        if (observeContent) active.dispatchContent(BLOCK, id, hook, snapshot);
        if (!observeEvent) return false;
        snapshot.put("event", event);
        return active.emit(event, id.toString(), snapshot);
    }

    synchronized void lifecycle(ScriptContentKind kind, ResourceLocation id, String hook,
                                Supplier<Map<String, Object>> data) {
        if (runtime != null) {
            if (!runtime.listensContent(kind, id, hook)) return;
            if (pending.isEmpty()) {
                runtime.dispatchContent(kind, id, hook, data.get());
                return;
            }
        }
        if (pending.size() == MAX_PENDING) {
            if (!reportedOverflow) LOGGER.warn("Script content lifecycle queue is full");
            reportedOverflow = true;
            return;
        }
        pending.addLast(new Pending(kind, id, hook, data.get()));
    }

    void captureRemoval(ServerLevel level, BlockPos pos, ResourceLocation id, BlockState previous, boolean moving,
                        @Nullable ScriptContentInventory inventory) {
        Address address = new Address(level, pos.immutable());
        if (capturedRemovals.containsKey(address)) return;
        LevelChunk chunk = inventory == null ? null : level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        capturedRemovals.put(address, new Removal(address, id, previous, moving, inventory, chunk));
    }

    void rollbackRemoval(ServerLevel level, BlockPos pos, ResourceLocation id) {
        Address address = new Address(level, pos);
        Removal removal = capturedRemovals.get(address);
        if (removal != null && removal.id().equals(id)) capturedRemovals.remove(address);
    }

    boolean settleRemoval(ServerLevel level, BlockPos pos, BlockState replacement) {
        if (capturedRemovals.isEmpty()) return false;
        Removal removal = capturedRemovals.remove(new Address(level, pos));
        if (removal == null) return false;
        settled(removal, replacement);
        return true;
    }

    private void settled(Removal removal, BlockState replacement) {
        Address address = removal.address();
        if (removal.inventory() != null) Containers.dropContents(address.level(), address.pos(), removal.inventory());
        if (replacement.is(removal.previous().getBlock())) return;
        blockRemoval(address.level(), address.pos(), removal.id(), removal.previous(), replacement, removal.moving());
    }

    void blockRemoval(ServerLevel level, BlockPos pos, ResourceLocation id, BlockState state,
                      BlockState replacement, boolean moving) {
        if (state.getBlock() instanceof ScriptContentBlock block) block.notifyRemoval(level, pos, state, replacement);
        lifecycle(BLOCK, id, "remove", () -> blockTransition(level, pos, state, "replacement", replacement, moving));
    }

    static Map<String, Object> blockTransition(ServerLevel level, BlockPos pos, BlockState state,
                                               String otherKey, BlockState other, boolean moving) {
        ResourceLocation dimension = level.dimension().location();
        Map<String, Object> data = ScriptBlock.snapshot(dimension, pos, state);
        data.put(otherKey, ScriptBlock.snapshot(dimension, pos, other));
        data.put("moving", moving);
        return data;
    }

    void inventoryChanged(ScriptContentInventory inventory) { changedInventories.add(inventory); }

    void tick() {
        if (!capturedRemovals.isEmpty()) {
            List<Removal> captured = List.copyOf(capturedRemovals.values());
            capturedRemovals.clear();
            for (Removal removal : captured) {
                Address address = removal.address();
                if (address.level().hasChunkAt(address.pos())) settled(removal, address.level().getBlockState(address.pos()));
                else if (removal.chunk() != null) settled(removal, removal.chunk().getBlockState(address.pos()));
            }
        }
        if (!changedInventories.isEmpty()) {
            List<ScriptContentInventory> changed = List.copyOf(changedInventories);
            changedInventories.clear();
            for (ScriptContentInventory inventory : changed) inventory.publishChanges(this);
        }
        synchronized (this) {
            if (runtime == null) return;
            for (int i = 0; i < DRAIN_PER_TICK && !pending.isEmpty(); i++) {
                Pending event = pending.removeFirst();
                runtime.dispatchContent(event.kind(), event.id(), event.hook(), event.data());
            }
            if (pending.size() < MAX_PENDING) reportedOverflow = false;
        }
    }
}
