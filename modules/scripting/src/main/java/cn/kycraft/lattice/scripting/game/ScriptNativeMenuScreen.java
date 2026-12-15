package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
final class ScriptNativeMenuScreen extends AbstractContainerScreen<ScriptNativeMenu> {
    private record Widget(AbstractWidget widget, int y) {}

    private final List<Widget> widgets = new ArrayList<>();
    private final ScriptNativeMenuWidgets content;
    private int scroll;
    private boolean widgetDrag;

    ScriptNativeMenuScreen(ScriptNativeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = menu.layout().width();
        imageHeight = menu.layout().height();
        content = new ScriptNativeMenuWidgets(menu.layout(), input -> ScriptGameClient.send(
                new ScriptGamePackets.NativeMenuInput(menu.containerId, menu.session(), input.id(), input.value())));
    }

    @SubscribeEvent
    static void registerScreens(RegisterMenuScreensEvent event) {
        for (MenuType<ScriptNativeMenu> type : ScriptNativeMenu.types()) event.register(type, ScriptNativeMenuScreen::new);
    }

    @Override protected void init() {
        super.init();
        widgets.clear();
        scroll = Math.min(scroll, scrollLimit());
        topPos = Math.max(4, (height - imageHeight) / 2) - scroll;
        int nextButton = 0;
        for (ScriptNativeMenuLayout.Cell cell : menu.layout().cells()) {
            boolean action = cell.node() instanceof ScriptMenuDefinition.Button;
            int id = action ? nextButton++ : -1;
            AbstractWidget widget = content.create(font, cell, leftPos, topPos, () -> {
                if (minecraft != null && minecraft.gameMode != null) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
                }
            });
            if (widget != null) widgets.add(new Widget(addRenderableWidget(widget), widget.getY() - topPos));
        }
        positionWidgets();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            widgetDrag = false;
            for (Widget entry : widgets) {
                AbstractWidget widget = entry.widget();
                if (!widget.mouseClicked(x, y, button)) continue;
                setFocused(widget);
                setDragging(true);
                widgetDrag = true;
                return true;
            }
            clearFocus();
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (widgetDrag && button == 0) {
            if (getFocused() != null) getFocused().mouseDragged(x, y, button, dx, dy);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (widgetDrag && button == 0) {
            widgetDrag = false;
            setDragging(false);
            if (getFocused() != null) getFocused().mouseReleased(x, y, button);
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (getFocused() instanceof EditBox edit && edit.canConsumeInput()
                && key != GLFW.GLFW_KEY_ESCAPE && key != GLFW.GLFW_KEY_TAB) {
            edit.keyPressed(key, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (super.mouseScrolled(mouseX, mouseY, horizontal, vertical)) return true;
        if (vertical == 0 || scrollLimit() == 0 || mouseX < leftPos || mouseX >= leftPos + imageWidth) {
            return false;
        }
        scroll = Math.clamp(scroll - (int) Math.round(vertical * 20), 0, scrollLimit());
        topPos = 4 - scroll;
        positionWidgets();
        return true;
    }

    private int scrollLimit() { return Math.max(0, imageHeight + 8 - height); }

    private void positionWidgets() {
        for (Widget widget : widgets) {
            AbstractWidget element = widget.widget();
            element.setY(topPos + widget.y());
            element.visible = element.getY() + element.getHeight() > 0 && element.getY() < height;
            if (!element.visible && getFocused() == element) clearFocus();
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        ScriptNativeMenuWidgets.drawLabel(graphics, font, title.getString(), 8, 7, imageWidth - 16);
    }

    @Override protected void renderBg(GuiGraphics graphics, float delta, int mouseX, int mouseY) {
        content.draw(graphics, font, leftPos, topPos, height, menu::progress);
    }
}
