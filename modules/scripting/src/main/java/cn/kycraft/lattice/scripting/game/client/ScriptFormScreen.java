package cn.kycraft.lattice.scripting.game.client;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.scripting.game.ScriptFormDefinition;
import cn.kycraft.lattice.scripting.game.ScriptGamePackets;
import cn.kycraft.lattice.scripting.game.ScriptGamePackets.FormInputKind;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

final class ScriptFormScreen extends Screen {
    private final UUID id;
    private final Screen previous;
    private final @Nullable BiConsumer<Boolean, String> respond;
    private final Map<String, Object> answers = new HashMap<>();
    private final Map<String, EditBox> edits = new HashMap<>();
    private final List<AbstractWidget> inputs = new ArrayList<>();
    private ScriptFormDefinition definition;
    private int revision;
    private List<FormattedCharSequence> message;
    private int left;
    private int contentWidth;
    private int top;
    private int fieldTop;
    private static final int ROW_HEIGHT = 22;
    private boolean replied;
    private boolean changed;
    private boolean submitting;

    ScriptFormScreen(UUID id, Screen previous, ScriptFormDefinition definition) {
        this(id, previous, definition, (cancelled, answers) ->
                ScriptGameClient.send(new ScriptGamePackets.Reply(id, cancelled, answers)));
    }

    ScriptFormScreen(UUID id, Screen previous, ScriptFormDefinition definition, BiConsumer<Boolean, String> respond) {
        this(id, previous, definition, 0, respond);
    }

    ScriptFormScreen(UUID id, Screen previous, ScriptFormDefinition definition, int revision) {
        this(id, previous, definition, revision, null);
    }

    private ScriptFormScreen(UUID id, Screen previous, ScriptFormDefinition definition, int revision,
                             @Nullable BiConsumer<Boolean, String> respond) {
        super(Component.literal(definition.title()));
        this.id = id;
        this.previous = previous;
        this.revision = revision;
        this.respond = respond;
        setDefinition(definition);
    }

    Screen previous() { return previous; }
    boolean matches(UUID request) { return id.equals(request); }
    int revision() { return revision; }

    private void setDefinition(ScriptFormDefinition definition) {
        this.definition = definition;
        answers.clear();
        for (ScriptFormDefinition.Field field : definition.fields()) answers.put(field.id(), field.initial());
    }

    void update(ScriptFormDefinition definition, int nextRevision) {
        String focused = null;
        int cursor = 0;
        for (Map.Entry<String, EditBox> entry : edits.entrySet()) {
            if (entry.getValue() == getFocused()) {
                focused = entry.getKey();
                cursor = entry.getValue().getCursorPosition();
                break;
            }
        }
        revision = nextRevision;
        changed = false;
        submitting = false;
        setDefinition(definition);
        rebuildWidgets();
        EditBox edit = edits.get(focused);
        if (edit != null) {
            setInitialFocus(edit);
            edit.moveCursorTo(cursor, false);
        }
    }

    @Override public Component getTitle() { return Component.literal(definition.title()); }

    @Override
    protected void init() {
        edits.clear();
        inputs.clear();
        int count = definition.fields().size();
        int actionHeight = definition.actions().isEmpty() ? 0 : ROW_HEIGHT + 2;
        contentWidth = Math.max(1, Math.min(340, width - 20));
        left = (width - contentWidth) / 2;
        List<FormattedCharSequence> lines = font.split(Component.literal(definition.message()), contentWidth);
        int textLines = Math.max(0, Math.min(lines.size(), (height - count * ROW_HEIGHT - actionHeight - 50) / 10));
        message = lines.subList(0, textLines);
        int formHeight = 44 + textLines * 10 + count * ROW_HEIGHT + actionHeight;
        top = Math.max(4, (height - formHeight) / 2);
        fieldTop = top + 16 + textLines * 10;
        int y = fieldTop;
        EditBox firstEdit = null;
        for (ScriptFormDefinition.Field field : definition.fields()) {
            if (field.kind() == ScriptFormDefinition.Kind.TEXT) {
                EditBox input = new EditBox(font, left + contentWidth / 2, y, contentWidth - contentWidth / 2, 20,
                        Component.literal(field.label()));
                input.setMaxLength(field.maxLength());
                input.setValue((String) answers.get(field.id()));
                input.setResponder(text -> answer(field, text));
                addInput(input, true);
                edits.put(field.id(), input);
                if (firstEdit == null) firstEdit = input;
            } else {
                addInput(Button.builder(choiceText(field), button -> {
                    if (field.kind() == ScriptFormDefinition.Kind.TOGGLE) {
                        answer(field, !(Boolean) answers.get(field.id()));
                    } else {
                        List<String> options = field.options();
                        answer(field, options.get((options.indexOf(answers.get(field.id())) + 1) % options.size()));
                    }
                    button.setMessage(choiceText(field));
                }).bounds(left + contentWidth / 2, y, contentWidth - contentWidth / 2, 20).build(), true);
            }
            y += ROW_HEIGHT;
        }
        List<ScriptFormDefinition.Action> actions = definition.actions();
        if (!actions.isEmpty()) {
            int actionWidth = (contentWidth - 4 * (actions.size() - 1)) / actions.size();
            int x = left;
            for (ScriptFormDefinition.Action action : actions) {
                addInput(Button.builder(Component.literal(action.label()), button -> sendInput(FormInputKind.ACTION, action.id()))
                        .bounds(x, y + 2, actionWidth, 20).build(), action.enabled());
                x += actionWidth + 4;
            }
            y += actionHeight;
        }
        int buttonWidth = Math.max(1, (contentWidth - 4) / 2);
        addInput(Button.builder(Component.translatable("gui.done"), button -> finish(false))
                .bounds(left, y + 3, buttonWidth, 20).build(), true);
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> finish(true))
                .bounds(left + buttonWidth + 4, y + 3, buttonWidth, 20).build());
        if (firstEdit != null && !submitting) setInitialFocus(firstEdit);
    }

    private void addInput(AbstractWidget input, boolean enabled) {
        input.active = enabled && !submitting;
        inputs.add(addRenderableWidget(input));
    }

    private void answer(ScriptFormDefinition.Field field, Object value) {
        Object previous = answers.put(field.id(), value);
        if (revision > 0 && !value.equals(previous)) changed = true;
    }

    @Override
    public void tick() {
        if (changed && !submitting) sendInput(FormInputKind.CHANGE, "");
    }

    private Component choiceText(ScriptFormDefinition.Field field) {
        Object value = answers.get(field.id());
        if (value instanceof Boolean checked) {
            return Component.translatable(checked ? "options.on" : "options.off");
        }
        return Component.literal((String) value);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, font.plainSubstrByWidth(definition.title(), contentWidth), width / 2, top, 0xFFFFFF);
        int lineY = top + 12;
        for (FormattedCharSequence line : message) {
            graphics.drawString(font, line, left, lineY, 0xDDDDDD);
            lineY += 10;
        }
        int y = fieldTop;
        for (ScriptFormDefinition.Field field : definition.fields()) {
            graphics.drawString(font, font.plainSubstrByWidth(field.label(), contentWidth / 2 - 6), left, y + 6, 0xFFFFFF);
            y += ROW_HEIGHT;
        }
    }

    @Override public void onClose() { finish(true); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { reply(true); }

    void dismiss(UUID request) {
        if (!matches(request)) return;
        replied = true;
        if (minecraft != null) minecraft.setScreen(previous);
    }

    private void finish(boolean cancelled) {
        if (revision > 0 && !cancelled) {
            if (replied || submitting || !sendInput(FormInputKind.SUBMIT, "")) return;
            submitting = true;
            clearFocus();
            for (AbstractWidget input : inputs) input.active = false;
            return;
        }
        reply(cancelled);
        if (minecraft != null) minecraft.setScreen(previous);
    }

    private void reply(boolean cancelled) {
        if (replied) return;
        replied = true;
        if (respond == null) {
            sendInput(FormInputKind.CANCEL, "");
            return;
        }
        respond.accept(cancelled, cancelled ? "{}" : encodeAnswers());
    }

    private boolean sendInput(FormInputKind kind, String action) {
        changed = false;
        return ScriptGameClient.send(new ScriptGamePackets.FormInput(id, revision, kind, action,
                kind == FormInputKind.CANCEL ? "{}" : encodeAnswers()));
    }

    private String encodeAnswers() {
        JsonObject result = new JsonObject();
        for (Map.Entry<String, Object> entry : answers.entrySet()) {
            if (entry.getValue() instanceof Boolean value) result.addProperty(entry.getKey(), value);
            else result.addProperty(entry.getKey(), (String) entry.getValue());
        }
        return result.toString();
    }
}
