package cn.kycraft.lattice.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ProgressBar;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Slider;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.FlexDirection;
import cn.kycraft.lattice.scripting.game.ScriptMenuDefinition;
import cn.kycraft.lattice.scripting.game.ScriptMenuProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class LdScriptMenuProvider implements ScriptMenuProvider {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, LdLibUiProvider.MOD_ID);
    static final Supplier<MenuType<ModularUIContainerMenu>> MENU = MENUS.register("script",
            () -> IMenuTypeExtension.create(LdScriptMenuProvider::clientMenu));
    private static volatile @Nullable Composition composition;

    @FunctionalInterface
    public interface Composition {
        UIElement build(List<ScriptMenuDefinition.Node> nodes, boolean client, Consumer<String> action,
                        Function<String, Float> progress, Consumer<ScriptMenuDefinition.ControlInput> input);
    }

    static void register(IEventBus bus) {
        MENUS.register(bus);
        bus.addListener(LdScriptMenuProvider::registerCapability);
    }

    private static void registerCapability(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Capability.TYPE, Capability.CODEC, (payload, context) -> {});
    }

    public static synchronized void installComposition(IEventBus bus, Composition provider) {
        if (composition != null) throw new IllegalStateException("A script Compose provider is already installed");
        composition = Objects.requireNonNull(provider);
        bus.addListener(LdScriptMenuProvider::registerCompositionCapability);
    }

    private static void registerCompositionCapability(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(ComposeCapability.TYPE, ComposeCapability.CODEC, (payload, context) -> {});
    }

    @Override public boolean supports(ServerPlayer player) {
        return NetworkRegistry.hasChannel(player.connection, Capability.TYPE.id());
    }

    @Override public boolean compositionAvailable() { return composition != null; }

    @Override public boolean supports(ServerPlayer player, ScriptMenuDefinition definition) {
        return supports(player) && (!definition.hasComposition()
                || (compositionAvailable() && NetworkRegistry.hasChannel(player.connection, ComposeCapability.TYPE.id())));
    }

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
                return menu(window, inventory, session, definition, storage, valid, id -> action.accept(window, id), progress,
                        control -> input.accept(window, control));
            }

            @Override public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
                buffer.writeUUID(session);
                buffer.writeUtf(definition.encoded(), ScriptMenuDefinition.MAX_LENGTH);
            }
        }).orElse(0);
    }

    private static ModularUIContainerMenu clientMenu(int window, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        UUID session = buffer.readUUID();
        ScriptMenuDefinition definition = ScriptMenuDefinition.decode(buffer.readUtf(ScriptMenuDefinition.MAX_LENGTH));
        if (definition.backend() != ScriptMenuDefinition.Backend.LDLIB) {
            throw new IllegalArgumentException("Invalid LDLib script menu definition");
        }
        Container storage = definition.storageSize() == 0 ? null : new SimpleContainer(definition.storageSize());
        return menu(window, inventory, session, definition, storage, () -> true, ignored -> {}, definition.progress()::get,
                ignored -> {});
    }

    private static ModularUIContainerMenu menu(int window, Inventory inventory, UUID session, ScriptMenuDefinition definition,
                                               @Nullable Container storage, BooleanSupplier valid, Consumer<String> action,
                                               Function<String, Float> progress,
                                               Consumer<ScriptMenuDefinition.ControlInput> input) {
        return new ModularUIContainerMenu(MENU.get(), window, inventory, new PlayerUIMenuType.PlayerUIHolder() {
            @Override public ModularUI createUI(Player viewer) {
                UIElement root = new UIElement().layout(layout -> layout.width(definition.width()).paddingAll(5));
                boolean client = viewer.level().isClientSide();
                // Register before creating children so both halves use the same LDLib2 RPC index.
                root.onMessage("action", tag -> {
                    if (!client && currentSession(tag, session)) action.accept(tag.getString("id"));
                });
                root.onMessage("input", tag -> {
                    if (!client && currentSession(tag, session) && tag.contains("value", Tag.TAG_STRING)) {
                        input.accept(new ScriptMenuDefinition.ControlInput(tag.getString("id"), tag.getString("value")));
                    }
                });
                build(root, definition.children(), inventory, storage,
                        id -> root.sendMessage("action", message(session, id)), progress, change -> {
                            CompoundTag data = message(session, change.id());
                            data.putString("value", change.value());
                            root.sendMessage("input", data);
                        });
                return ModularUI.of(UI.of(root, StylesheetManager.MODERN), viewer);
            }

            @Override public boolean isStillValid(Player viewer) { return valid.getAsBoolean(); }
        });
    }

    private static boolean currentSession(CompoundTag tag, UUID session) {
        return tag.hasUUID("session") && session.equals(tag.getUUID("session"));
    }

    private static CompoundTag message(UUID session, String id) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("session", session);
        tag.putString("id", id);
        return tag;
    }

    private static void build(UIElement parent, List<ScriptMenuDefinition.Node> nodes, Inventory inventory,
                              @Nullable Container storage, Consumer<String> action, Function<String, Float> values,
                              Consumer<ScriptMenuDefinition.ControlInput> input) {
        for (ScriptMenuDefinition.Node node : nodes) {
            UIElement element = switch (node) {
                case ScriptMenuDefinition.Group group -> {
                    UIElement child = new UIElement();
                    if (group.row()) child.getLayout().flexDirection(FlexDirection.ROW);
                    build(child, group.children(), inventory, storage, action, values, input);
                    yield child;
                }
                case ScriptMenuDefinition.Text label -> new Label().setValue(Component.literal(label.text()));
                case ScriptMenuDefinition.Button button -> {
                    Button widget = new Button().setText(Component.literal(button.label()));
                    widget.setId(button.id());
                    widget.setOnClick(event -> action.accept(button.id()));
                    yield widget;
                }
                case ScriptMenuDefinition.ItemSlot slot -> new ItemSlot(new Slot(
                        slot.player() ? inventory : Objects.requireNonNull(storage), slot.index(), 0, 0));
                case ScriptMenuDefinition.Progress progress -> {
                    ProgressBar bar = new ProgressBar().setValue(progress.value());
                    bar.layout(layout -> layout.width(progress.width()).height(progress.height()));
                    if (!progress.id().isEmpty()) {
                        bar.setId(progress.id());
                        bar.addSyncValue(DataBindingBuilder.floatValS2C(() -> values.apply(progress.id()))
                                .name("progress").onRemoteSyncReceived(bar::setValue)
                                .build(inventory.player.level().isClientSide()).getSyncValue());
                    }
                    yield bar;
                }
                case ScriptMenuDefinition.Composition child -> {
                    Composition adapter = composition;
                    if (adapter == null) throw new IllegalStateException("The Compose script menu adapter is unavailable");
                    yield adapter.build(child.children(), inventory.player.level().isClientSide(), action, values, input);
                }
                case ScriptMenuDefinition.Spacer spacer -> new UIElement().layout(layout ->
                        layout.width(spacer.width()).height(spacer.height()));
                case ScriptMenuDefinition.Control control -> control(control, input);
                case ScriptMenuDefinition.Image image -> image(image);
                case ScriptMenuDefinition.ItemIcon item -> itemIcon(item);
            };
            parent.addChild(element);
        }
    }

    private static UIElement control(ScriptMenuDefinition.Control definition, Consumer<ScriptMenuDefinition.ControlInput> input) {
        Consumer<String> changed = value -> input.accept(new ScriptMenuDefinition.ControlInput(definition.id(), value));
        UIElement widget = switch (definition.kind()) {
            case TEXT -> new TextField().setTextValidator(definition::acceptsText)
                    .setText(definition.initial(), false).setTextResponder(changed);
            case TOGGLE -> new Switch().setOn(Boolean.parseBoolean(definition.initial()), false)
                    .setOnSwitchChanged(value -> changed.accept(Boolean.toString(value)));
            case SLIDER -> slider(definition, changed);
            case CHOICE -> new Selector<String>().setCandidateUIProvider(value ->
                            new Label().setValue(value == null ? Component.empty() : Component.literal(value)))
                    .setCandidates(definition.choices()).setSelected(definition.initial(), false).setOnValueChanged(changed);
        };
        widget.setId(definition.id());
        widget.layout(layout -> layout.width(definition.width()));
        return new UIElement().addChild(new Label().setValue(Component.literal(definition.label()))).addChild(widget);
    }

    public static Slider slider(ScriptMenuDefinition.Control definition, Consumer<String> changed) {
        Slider slider = new Slider.Horizontal();
        double initial = Double.parseDouble(definition.initial());
        slider.setNormalizedValue((float) definition.sliderFraction(initial), false);
        slider.sliderStyle(style -> style.sliderStep((float) (definition.step() / (definition.maximum() - definition.minimum()))));
        slider.setOnValueChanged(fraction -> {
            double snapped = definition.sliderValue(fraction);
            slider.setNormalizedValue((float) definition.sliderFraction(snapped), false);
            changed.accept(Double.toString(snapped));
        });
        return slider;
    }

    public static UIElement image(ScriptMenuDefinition.Image image) {
        return new UIElement().layout(layout -> layout.width(image.width()).height(image.height()))
                .style(style -> style.backgroundTexture(SpriteTexture.of(image.texture())));
    }

    public static UIElement itemIcon(ScriptMenuDefinition.ItemIcon item) {
        return new UIElement().layout(layout -> layout.width(item.width()).height(item.height()))
                .style(style -> style.backgroundTexture(new ItemStackTexture(new ItemStack(BuiltInRegistries.ITEM.get(item.item())))));
    }

    private record Capability() implements CustomPacketPayload {
        private static final Type<Capability> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                LdLibUiProvider.MOD_ID, "script_menu_v2"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Capability> CODEC = StreamCodec.unit(new Capability());

        @Override public Type<Capability> type() { return TYPE; }
    }

    private record ComposeCapability() implements CustomPacketPayload {
        private static final Type<ComposeCapability> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                LdLibUiProvider.MOD_ID, "script_menu_compose"));
        private static final StreamCodec<RegistryFriendlyByteBuf, ComposeCapability> CODEC = StreamCodec.unit(new ComposeCapability());

        @Override public Type<ComposeCapability> type() { return TYPE; }
    }
}
