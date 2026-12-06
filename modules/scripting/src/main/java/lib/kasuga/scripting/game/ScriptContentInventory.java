package lib.kasuga.scripting.game;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The persistent container of a script-registered block. Uses vanilla slots and menu packets. */
final class ScriptContentInventory extends ScriptContentBlock.Storage implements Container, MenuProvider {
    private static final List<MenuType<ChestMenu>> MENU_TYPES = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2,
            MenuType.GENERIC_9x3, MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6);

    private final ScriptContentDefinitions.Inventory definition;
    private final NonNullList<ItemStack> items;
    private final NonNullList<ItemStack> observed;
    private final IItemHandler automation = new InvWrapper(this);

    ScriptContentInventory(BlockEntityType<?> type, BlockPos pos, BlockState state, ScriptContentDefinitions.Inventory definition) {
        super(type, pos, state);
        this.definition = definition;
        items = NonNullList.withSize(definition.rows() * 9, ItemStack.EMPTY);
        observed = NonNullList.withSize(items.size(), ItemStack.EMPTY);
    }

    IItemHandler automation() { return automation; }

    @Override
    public int getContainerSize() { return items.size(); }

    @Override
    public boolean isEmpty() {
        for (ItemStack item : items) if (!item.isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) { return items.get(slot); }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) setChanged();
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) { return ContainerHelper.takeItem(items, slot); }

    @Override
    public void setItem(int slot, ItemStack item) {
        items.set(slot, item.copyWithCount(Math.min(item.getCount(), getMaxStackSize(item))));
        setChanged();
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        Level level = getLevel();
        return level != null && !isRemoved() && player.level() == level && level.hasChunkAt(getBlockPos())
                && Container.stillValidBlockEntity(this, player);
    }

    @Override
    public Component getDisplayName() {
        return definition.title().isEmpty() ? getBlockState().getBlock().getName() : Component.literal(definition.title());
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int menuId, Inventory playerInventory, Player player) {
        if (!stillValid(player)) return null;
        return new ChestMenu(MENU_TYPES.get(definition.rows() - 1), menuId, playerInventory, this, definition.rows()) {
            @Override
            public void clicked(int slot, int button, ClickType click, Player actor) {
                if (!(actor instanceof ServerPlayer serverPlayer)
                        || !(getBlockState().getBlock() instanceof ScriptContentBlock block)) {
                    super.clicked(slot, button, click, actor);
                    return;
                }
                if (block.inventoryInput(ScriptContentInventory.this, this, serverPlayer, slot, button, click, true)) {
                    broadcastFullState();
                    return;
                }
                super.clicked(slot, button, click, actor);
                block.inventoryInput(ScriptContentInventory.this, this, serverPlayer, slot, button, click, false);
            }
        };
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
        for (int i = 0; i < items.size(); i++) observed.set(i, items.get(i).copy());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (isRemoved() || !(getLevel() instanceof ServerLevel level)
                || level.captureBlockSnapshots || level.restoringBlockSnapshots) return;
        if (getBlockState().getBlock() instanceof ScriptContentBlock block) block.inventoryChanged(level, this);
    }

    void publishChanges(ScriptContentEvents events) {
        if (isRemoved() || !(getLevel() instanceof ServerLevel level)
                || !(getBlockState().getBlock() instanceof ScriptContentBlock block)) return;
        List<Integer> changed = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            ItemStack current = items.get(index);
            if (ItemStack.matches(observed.get(index), current)) continue;
            observed.set(index, current.copy());
            changed.add(index);
        }
        if (changed.isEmpty()) return;

        events.behavior(ScriptContentKind.BLOCK, block.scriptId(), "inventory_change", () -> {
            Map<String, Object> snapshot = ScriptBlock.snapshot(level.dimension().location(), getBlockPos(), getBlockState());
            List<Map<String, Object>> slots = new ArrayList<>(changed.size());
            for (int index : changed) slots.add(ScriptInventory.slotSnapshot(index, items.get(index)));
            snapshot.put("changedSlots", slots);
            return snapshot;
        });
    }
}
