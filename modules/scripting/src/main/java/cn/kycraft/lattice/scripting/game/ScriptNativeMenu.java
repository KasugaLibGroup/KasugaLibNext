package cn.kycraft.lattice.scripting.game;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

final class ScriptNativeMenu extends AbstractContainerMenu {
    private static final int PROGRESS_SCALE = 10_000;
    private static final Map<ResourceLocation, NativeType> TYPES = new LinkedHashMap<>();

    private final @Nullable Container storage;
    private final BooleanSupplier valid;
    private final Consumer<String> action;
    private final Consumer<ScriptMenuDefinition.ControlInput> input;
    private final UUID session;
    private final ScriptMenuDefinition definition;
    private final ScriptNativeMenuLayout layout;
    private final List<Slot> playerSlots = new ArrayList<>();
    private final List<Slot> storageSlots = new ArrayList<>();
    private final List<String> actions = new ArrayList<>();
    private final Map<String, Float> clientProgress = new LinkedHashMap<>();

    private ScriptNativeMenu(MenuType<ScriptNativeMenu> type, int window, Inventory inventory,
                             UUID session, ScriptMenuDefinition definition, @Nullable Container storage,
                             BooleanSupplier valid, Consumer<String> action,
                             Consumer<ScriptMenuDefinition.ControlInput> input,
                             @Nullable Function<String, Float> progress) {
        super(type, window);
        this.storage = storage;
        this.valid = valid;
        this.action = action;
        this.input = input;
        this.session = session;
        this.definition = definition;
        layout = ScriptNativeMenuLayout.of(definition);
        for (Map.Entry<String, Float> initial : definition.progress().entrySet()) {
            String id = initial.getKey();
            clientProgress.put(id, initial.getValue());
            addDataSlot(new DataSlot() {
                @Override public int get() {
                    return Math.round(PROGRESS_SCALE * (progress == null ? clientProgress.get(id) : progress.apply(id)));
                }
                @Override public void set(int value) {
                    if (progress == null) clientProgress.put(id, Math.clamp(value, 0, PROGRESS_SCALE) / (float) PROGRESS_SCALE);
                }
            });
        }
        for (ScriptNativeMenuLayout.Cell cell : layout.cells()) {
            if (cell.node() instanceof ScriptMenuDefinition.Button button) actions.add(button.id());
            if (cell.node() instanceof ScriptMenuDefinition.ItemSlot slot) {
                Container container = slot.player() ? inventory : Objects.requireNonNull(storage);
                Slot nativeSlot = addSlot(new Slot(container, slot.index(), cell.x() + 1, cell.y() + 1) {
                    @Override public boolean mayPlace(ItemStack stack) {
                        return container.canPlaceItem(getSlotIndex(), stack);
                    }
                });
                (slot.player() ? playerSlots : storageSlots).add(nativeSlot);
            }
        }
        if (storage != null) storage.startOpen(inventory.player);
    }

    static MenuType<ScriptNativeMenu> type(ResourceLocation id) {
        NativeType entry = new NativeType();
        if (TYPES.putIfAbsent(id, entry) != null) throw new IllegalStateException("Duplicate script menu type " + id);
        return entry.type;
    }

    static Collection<MenuType<ScriptNativeMenu>> types() {
        List<MenuType<ScriptNativeMenu>> result = new ArrayList<>();
        for (NativeType entry : TYPES.values()) result.add(entry.type);
        return result;
    }

    static @Nullable ScriptMenuProvider provider(ResourceLocation id) { return TYPES.get(id); }

    ScriptNativeMenuLayout layout() { return layout; }

    float progress(ScriptMenuDefinition.Progress node) { return clientProgress.getOrDefault(node.id(), node.value()); }

    UUID session() { return session; }

    void receiveInput(ServerPlayer player, UUID session, String id, String value) {
        if (!this.session.equals(session) || player.isSpectator() || player.containerMenu != this
                || !stillValid(player) || !definition.controls().containsKey(id)) return;
        input.accept(new ScriptMenuDefinition.ControlInput(id, value));
    }

    @Override public boolean stillValid(Player player) { return valid.getAsBoolean(); }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (!(player instanceof ServerPlayer) || player.isSpectator() || player.containerMenu != this
                || !stillValid(player) || button < 0 || button >= actions.size()) return false;
        action.accept(actions.get(button));
        return true;
    }

    @Override public void removed(Player player) {
        super.removed(player);
        if (storage != null) storage.stopOpen(player);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        ItemStack stack = source.getItem();
        if (stack.isEmpty() || !source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = stack.copy();
        List<Slot> targets = source.container == storage ? playerSlots : storageSlots;
        transfer(stack, targets, false);
        transfer(stack, targets, true);
        if (stack.getCount() == original.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        else source.setChanged();
        source.onTake(player, stack);
        return original;
    }

    private static void transfer(ItemStack stack, List<Slot> targets, boolean empty) {
        for (Slot slot : targets) {
            if (stack.isEmpty()) return;
            ItemStack present = slot.getItem();
            if (present.isEmpty() != empty || !slot.mayPlace(stack)) continue;
            if (!empty && !ItemStack.isSameItemSameComponents(stack, present)) continue;
            int amount = Math.min(stack.getCount(), slot.getMaxStackSize(stack) - present.getCount());
            if (amount <= 0) continue;
            if (empty) slot.setByPlayer(stack.split(amount));
            else {
                stack.shrink(amount);
                present.grow(amount);
                slot.setChanged();
            }
        }
    }

    private static final class NativeType implements ScriptMenuProvider {
        private final MenuType<ScriptNativeMenu> type = IMenuTypeExtension.create(this::clientMenu);

        @Override public boolean supports(ServerPlayer player) { return ScriptGamePackets.nativeMenus(player); }

        @Override
        public int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                        BooleanSupplier valid, BiConsumer<Integer, String> action) {
            return open(player, definition, storage, valid, action, definition.progress()::get);
        }

        @Override
        public int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                        BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress) {
            return open(player, definition, storage, valid, action, progress, (window, input) -> {});
        }

        @Override
        public int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                        BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress,
                        BiConsumer<Integer, ScriptMenuDefinition.ControlInput> input) {
            UUID session = UUID.randomUUID();
            return player.openMenu(new MenuProvider() {
                @Override public Component getDisplayName() { return Component.literal(definition.title()); }

                @Override public AbstractContainerMenu createMenu(int window, Inventory inventory, Player viewer) {
                    return new ScriptNativeMenu(type, window, inventory, session, definition, storage, valid,
                            id -> action.accept(window, id), control -> input.accept(window, control), progress);
                }

                @Override public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
                    buffer.writeUUID(session);
                    buffer.writeUtf(definition.encoded(), ScriptMenuDefinition.MAX_LENGTH);
                }
            }).orElse(0);
        }

        private ScriptNativeMenu clientMenu(int window, Inventory inventory, RegistryFriendlyByteBuf buffer) {
            UUID session = buffer.readUUID();
            ScriptMenuDefinition definition = ScriptMenuDefinition.decode(buffer.readUtf(ScriptMenuDefinition.MAX_LENGTH));
            if (definition.backend() != ScriptMenuDefinition.Backend.VANILLA) {
                throw new IllegalArgumentException("Invalid native script menu definition");
            }
            Container storage = definition.storageSize() == 0 ? null : new SimpleContainer(definition.storageSize());
            return new ScriptNativeMenu(type, window, inventory, session, definition, storage, () -> true,
                    ignored -> {}, ignored -> {}, null);
        }
    }
}
