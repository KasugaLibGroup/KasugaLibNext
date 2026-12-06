package lib.kasuga.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.FlexDirection;
import lib.kasuga.scripting.game.ScriptMenuDefinition;
import lib.kasuga.scripting.game.ScriptMenuProvider;
import net.minecraft.core.registries.Registries;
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
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class LdScriptMenuProvider implements ScriptMenuProvider {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, LdLibUiProvider.MOD_ID);
    static final Supplier<MenuType<ModularUIContainerMenu>> MENU = MENUS.register("script",
            () -> IMenuTypeExtension.create(LdScriptMenuProvider::clientMenu));

    static void register(IEventBus bus) {
        MENUS.register(bus);
        bus.addListener(LdScriptMenuProvider::registerCapability);
    }

    private static void registerCapability(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Capability.TYPE, Capability.CODEC, (payload, context) -> {});
    }

    @Override public boolean supports(ServerPlayer player) {
        return NetworkRegistry.hasChannel(player.connection, Capability.TYPE.id());
    }

    @Override
    public int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                    BooleanSupplier valid, BiConsumer<Integer, String> action) {
        return player.openMenu(new MenuProvider() {
            @Override public Component getDisplayName() { return Component.literal(definition.title()); }

            @Override public AbstractContainerMenu createMenu(int window, Inventory inventory, Player viewer) {
                return menu(window, inventory, definition, storage, valid, id -> action.accept(window, id));
            }

            @Override public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
                buffer.writeUtf(definition.encoded(), ScriptMenuDefinition.MAX_LENGTH);
            }
        }).orElse(0);
    }

    private static ModularUIContainerMenu clientMenu(int window, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        ScriptMenuDefinition definition = ScriptMenuDefinition.decode(buffer.readUtf(ScriptMenuDefinition.MAX_LENGTH));
        Container storage = definition.storageSize() == 0 ? null : new SimpleContainer(definition.storageSize());
        return menu(window, inventory, definition, storage, () -> true, ignored -> {});
    }

    private static ModularUIContainerMenu menu(int window, Inventory inventory, ScriptMenuDefinition definition,
                                               @Nullable Container storage, BooleanSupplier valid, Consumer<String> action) {
        return new ModularUIContainerMenu(MENU.get(), window, inventory, new PlayerUIMenuType.PlayerUIHolder() {
            @Override public ModularUI createUI(Player viewer) {
                UIElement root = new UIElement().layout(layout -> layout.width(definition.width()).paddingAll(5));
                build(root, definition.children(), inventory, storage, action);
                return ModularUI.of(UI.of(root, StylesheetManager.MODERN), viewer);
            }

            @Override public boolean isStillValid(Player viewer) { return valid.getAsBoolean(); }
        });
    }

    private static void build(UIElement parent, List<ScriptMenuDefinition.Node> nodes, Inventory inventory,
                              @Nullable Container storage, Consumer<String> action) {
        for (ScriptMenuDefinition.Node node : nodes) {
            UIElement element = switch (node) {
                case ScriptMenuDefinition.Group group -> {
                    UIElement child = new UIElement();
                    if (group.row()) child.getLayout().flexDirection(FlexDirection.ROW);
                    build(child, group.children(), inventory, storage, action);
                    yield child;
                }
                case ScriptMenuDefinition.Text label -> new Label().setValue(Component.literal(label.text()));
                case ScriptMenuDefinition.Button button -> new Button().setText(Component.literal(button.label()))
                        .setOnServerClick(event -> action.accept(button.id()));
                case ScriptMenuDefinition.ItemSlot slot -> new ItemSlot(new Slot(
                        slot.player() ? inventory : Objects.requireNonNull(storage), slot.index(), 0, 0));
            };
            parent.addChild(element);
        }
    }

    private record Capability() implements CustomPacketPayload {
        private static final Type<Capability> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                LdLibUiProvider.MOD_ID, "script_menu"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Capability> CODEC = StreamCodec.unit(new Capability());

        @Override public Type<Capability> type() { return TYPE; }
    }
}
