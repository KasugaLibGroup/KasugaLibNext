package cn.kycraft.lattice.scripting.game;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

/** Client widgets shared by native menus and script panels. */
final class ScriptNativeMenuWidgets {
    private final ScriptNativeMenuLayout layout;
    private final Consumer<ScriptMenuDefinition.ControlInput> input;
    private final Map<String, String> values = new HashMap<>();
    private final Map<ScriptMenuDefinition.ItemIcon, ItemStack> icons = new HashMap<>();

    ScriptNativeMenuWidgets(ScriptNativeMenuLayout layout, Consumer<ScriptMenuDefinition.ControlInput> input) {
        this.layout = layout;
        this.input = input;
    }

    @Nullable AbstractWidget create(Font font, ScriptNativeMenuLayout.Cell cell, int left, int top, Runnable action) {
        int x = left + cell.x();
        int y = top + cell.y();
        int width = cell.width();
        if (cell.node() instanceof ScriptMenuDefinition.Button button) {
            return Button.builder(fitted(font, button.label(), width - 6), ignored -> action.run())
                    .bounds(x, y, width, cell.height()).build();
        }
        if (!(cell.node() instanceof ScriptMenuDefinition.Control control)) return null;
        y += ScriptNativeMenuLayout.CONTROL_TOP;
        String initial = values.getOrDefault(control.id(), control.initial());
        Component label = Component.literal(control.label());
        return switch (control.kind()) {
            case TEXT -> {
                EditBox edit = new EditBox(font, x, y, width, 20, label);
                edit.setMaxLength(control.maxLength());
                edit.setValue(initial);
                edit.setResponder(value -> changed(control, value));
                yield edit;
            }
            case TOGGLE -> CycleButton.onOffBuilder(Boolean.parseBoolean(initial)).displayOnlyValue()
                    .create(x, y, width, 20, label, (widget, value) -> changed(control, value.toString()));
            case SLIDER -> new ScriptSlider(font, control, x, y, width, Double.parseDouble(initial));
            case CHOICE -> CycleButton.<String>builder(value -> fitted(font, value, width - 6))
                    .withValues(control.choices()).withInitialValue(initial).displayOnlyValue()
                    .create(x, y, width, 20, label, (widget, value) -> changed(control, value));
        };
    }

    private void changed(ScriptMenuDefinition.Control control, String value) {
        String previous = values.getOrDefault(control.id(), control.initial());
        if (value.equals(previous)) return;
        values.put(control.id(), value);
        input.accept(new ScriptMenuDefinition.ControlInput(control.id(), value));
    }

    void draw(GuiGraphics graphics, Font font, int left, int top, int viewHeight,
              ToDoubleFunction<ScriptMenuDefinition.Progress> progress) {
        int right = left + layout.width();
        int bottom = top + layout.height();
        graphics.fill(left, top, right, bottom, 0xFF303030);
        graphics.fill(left + 1, top + 1, right - 1, bottom - 1, 0xFFC6C6C6);
        for (ScriptNativeMenuLayout.Cell cell : layout.cells()) {
            int x = left + cell.x();
            int y = top + cell.y();
            if (y + cell.height() <= 0 || y >= viewHeight) continue;
            switch (cell.node()) {
                case ScriptMenuDefinition.Text label -> drawLabel(graphics, font, label.text(), x, y, cell.width());
                case ScriptMenuDefinition.Control control -> drawLabel(graphics, font, control.label(), x, y, cell.width());
                case ScriptMenuDefinition.Image image ->
                        graphics.blit(image.texture(), x, y, 0, 0, cell.width(), cell.height(), cell.width(), cell.height());
                case ScriptMenuDefinition.ItemIcon item -> drawItem(graphics, item, cell, x, y);
                case ScriptMenuDefinition.ItemSlot ignored -> {
                    int size = ScriptNativeMenuLayout.SLOT_SIZE;
                    graphics.fill(x, y, x + size, y + size, 0xFF545454);
                    graphics.fill(x + 1, y + 1, x + size, y + size, 0xFFFFFFFF);
                    graphics.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF8B8B8B);
                }
                case ScriptMenuDefinition.Progress bar -> {
                    graphics.fill(x, y, x + cell.width(), y + cell.height(), 0xFF373737);
                    int filled = (int) Math.round((cell.width() - 2) * progress.applyAsDouble(bar));
                    if (filled > 0) {
                        graphics.fill(x + 1, y + 1, x + 1 + filled, y + cell.height() - 1, 0xFF629C4C);
                    }
                }
                default -> {}
            }
        }
    }

    private void drawItem(GuiGraphics graphics, ScriptMenuDefinition.ItemIcon item, ScriptNativeMenuLayout.Cell cell, int x, int y) {
        ItemStack stack = icons.computeIfAbsent(item, node -> new ItemStack(BuiltInRegistries.ITEM.get(node.item())));
        float size = Math.min(cell.width(), cell.height());
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x + (cell.width() - size) / 2, y + (cell.height() - size) / 2, 0);
            graphics.pose().scale(size / 16, size / 16, 1);
            graphics.renderFakeItem(stack, 0, 0);
        } finally {
            graphics.pose().popPose();
        }
    }

    static void drawLabel(GuiGraphics graphics, Font font, String text, int x, int y, int width) {
        graphics.drawString(font, fitted(font, text, width), x, y, 0x404040, false);
    }

    private static Component fitted(Font font, String text, int width) {
        return Component.literal(font.plainSubstrByWidth(text, width));
    }

    private final class ScriptSlider extends AbstractSliderButton {
        private final Font font;
        private final ScriptMenuDefinition.Control control;

        private ScriptSlider(Font font, ScriptMenuDefinition.Control control, int x, int y, int width, double value) {
            super(x, y, width, 20, Component.empty(), control.sliderFraction(value));
            this.font = font;
            this.control = control;
            updateMessage();
        }

        @Override protected void updateMessage() {
            String number = java.math.BigDecimal.valueOf(control.sliderValue(value)).round(java.math.MathContext.DECIMAL64)
                    .stripTrailingZeros().toString();
            setMessage(fitted(font, number, getWidth() - 8));
        }

        @Override protected void applyValue() {
            double stepped = control.sliderValue(value);
            value = control.sliderFraction(stepped);
            changed(control, Double.toString(stepped));
        }

        @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (!isFocused() || !active || (key != GLFW.GLFW_KEY_LEFT && key != GLFW.GLFW_KEY_RIGHT)) {
                return super.keyPressed(key, scanCode, modifiers);
            }
            double current = control.sliderValue(value);
            double next = Math.clamp(current + (key == GLFW.GLFW_KEY_LEFT ? -control.step() : control.step()),
                    control.minimum(), control.maximum());
            value = control.sliderFraction(next);
            applyValue();
            updateMessage();
            return true;
        }
    }
}
