package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.UIBackend;
import cn.kycraft.lattice.scene.ScenePose;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
final class ScriptPanelClient extends Screen implements ScriptPanel.View {
    private static final Set<ScriptPanelClient> HUD = new LinkedHashSet<>();
    private final Minecraft client = Minecraft.getInstance();
    private final Level level;
    private final ScriptPanel.Definition definition;
    private final ScriptNativeMenuLayout layout;
    private final ScriptNativeMenuWidgets content;
    private final Consumer<String> action;
    private final Map<String, Float> progress;
    private final List<Widget> widgets = new ArrayList<>();
    private final @Nullable Screen previous;
    private @Nullable Screen pointer;
    private int left;
    private int top;
    private int scroll;
    private boolean closed;

    private record Widget(AbstractWidget widget, int y) {}

    private ScriptPanelClient(ScriptPanel.Definition definition, Level level, Consumer<String> action,
                              Consumer<ScriptMenuDefinition.ControlInput> input) {
        super(Component.literal(definition.tree().title()));
        this.level = level;
        this.definition = definition;
        this.action = action;
        layout = ScriptNativeMenuLayout.of(definition.tree());
        content = new ScriptNativeMenuWidgets(layout, input);
        progress = new LinkedHashMap<>(definition.tree().progress());
        previous = definition.mode() != ScriptPanel.Mode.SCREEN ? null
                : client.screen instanceof ScriptPanelClient panel ? panel.previous : client.screen;
    }

    static ScriptPanel.View open(ScriptPanel.Definition definition, Consumer<String> action,
                                 Consumer<ScriptMenuDefinition.ControlInput> input) {
        Level level = ScriptGameClient.currentLevel();
        if (level == null) throw new IllegalStateException("A script panel requires a client world");
        ScriptPanelClient panel = new ScriptPanelClient(definition, level, action, input);
        switch (definition.mode()) {
            case SCREEN -> panel.client.setScreen(panel);
            case HUD -> HUD.add(panel);
            case WORLD -> {
                panel.init(panel.client, panel.layout.width(), panel.layout.height());
                backend().addRenderable(panel, panel.pose(Objects.requireNonNull(definition.placement())));
            }
        }
        return panel;
    }

    private static UIBackend backend() {
        UIBackend backend = Constants.UI_BACKEND;
        if (backend == null) throw new IllegalStateException("World UI is unavailable");
        return backend;
    }

    @Override public boolean openPointer() {
        Screen screen = backend().openPointer();
        if (screen == null || client.screen != screen) return false;
        pointer = screen;
        return true;
    }

    @SubscribeEvent
    static void renderHud(RenderGuiEvent.Post event) {
        for (ScriptPanelClient panel : List.copyOf(HUD)) {
            if (!panel.isClosed()) panel.draw(event.getGuiGraphics(), panel.definition.left(), panel.definition.top());
        }
    }

    @Override protected void init() {
        widgets.clear();
        scroll = Math.min(scroll, scrollLimit());
        left = Math.max(0, (width - layout.width()) / 2);
        top = Math.max(0, (height - layout.height()) / 2) - scroll;
        for (ScriptNativeMenuLayout.Cell cell : layout.cells()) {
            AbstractWidget widget = content.create(font, cell, left, top, () -> {
                if (cell.node() instanceof ScriptMenuDefinition.Button button) action.accept(button.id());
            });
            if (widget != null) widgets.add(new Widget(addRenderableWidget(widget), widget.getY() - top));
        }
        positionWidgets();
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (super.mouseScrolled(x, y, horizontal, vertical)) return true;
        if (vertical == 0 || scrollLimit() == 0 || x < left || x >= left + layout.width()) return false;
        scroll = Math.clamp(scroll - (int) Math.round(vertical * 20), 0, scrollLimit());
        top = -scroll;
        positionWidgets();
        return true;
    }

    private int scrollLimit() { return Math.max(0, layout.height() - height); }

    private void positionWidgets() {
        for (Widget entry : widgets) {
            AbstractWidget widget = entry.widget();
            widget.setY(top + entry.y());
            widget.visible = widget.getY() + widget.getHeight() > 0 && widget.getY() < height;
            if (!widget.visible && getFocused() == widget) clearFocus();
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float tick) {
        draw(graphics, left, top);
        super.render(graphics, mouseX, mouseY, tick);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float tick) {}

    private void draw(GuiGraphics graphics, int left, int top) {
        int viewHeight = definition.mode() == ScriptPanel.Mode.HUD ? graphics.guiHeight() : height;
        content.draw(graphics, client.font, left, top, viewHeight, bar -> progress.getOrDefault(bar.id(), bar.value()));
        ScriptNativeMenuWidgets.drawLabel(graphics, client.font, getTitle().getString(), left + 8, top + 7, layout.width() - 16);
    }

    @Override public void setProgress(String id, float value) { progress.put(id, value); }
    @Override public void placement(ScriptPanel.Placement placement) { backend().setPlacement(this, pose(placement)); }

    private ScenePose pose(ScriptPanel.Placement placement) {
        Matrix4f transform = new Matrix4f().rotateYXZ((float) Math.toRadians(placement.yaw()),
                        (float) Math.toRadians(placement.pitch()), (float) Math.toRadians(placement.roll()))
                .scale(placement.scale(), -placement.scale(), 1).translate(-layout.width() / 2f, -layout.height() / 2f, 0);
        return new ScenePose(placement.position(), transform);
    }

    @Override public boolean isClosed() {
        if (!closed && (ScriptGameClient.currentLevel() != level
                || definition.mode() == ScriptPanel.Mode.SCREEN && client.screen != this)) close();
        return closed;
    }

    @Override public void onClose() { close(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        switch (definition.mode()) {
            case SCREEN -> {
                if (client.screen == this) client.setScreen(ScriptGameClient.currentLevel() == level ? previous : null);
            }
            case HUD -> HUD.remove(this);
            case WORLD -> {
                backend().removeRenderable(this);
                if (pointer != null && client.screen == pointer) pointer.onClose();
                pointer = null;
            }
        }
    }
}
