package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptUiClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** Provides script access to screens, overlays, HUD elements, and world panels. */
public final class ScriptUi implements ReusableScriptHandle {
    private final ScriptGame game;
    private final Map<ResourceLocation, ScriptPanel> panels = new HashMap<>();
    private ScriptHostResources.Resource form;

    ScriptUi(ScriptGame game) { this.game = game; }

    @Api public void form(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        form(ScriptFormDefinition.parse(GameData.object(definition).toString()), false, callback);
    }

    @Api public void configuration(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        game.requireOwner();
        game.runtime.requireClient();
        ScriptFormDefinition spec = ScriptFormDefinition.parse(GameData.object(definition).toString());
        JsonElement config = game.host().readConfig();
        form(config instanceof JsonObject object ? spec.initialValues(object) : spec, true, callback);
    }

    private void form(ScriptFormDefinition spec, boolean saveConfig, ScriptFunction callback) throws ScriptException {
        game.schedule(callback, completion -> {
            game.runtime.requireClient();
            if (form != null && !form.isClosed()) form.close();
            ScriptUiClient.LocalForm local = ScriptUiClient.open(spec, (cancelled, answers) -> {
                if (cancelled) {
                    completion.complete(Map.of("status", "cancelled"), null);
                    return;
                }
                try {
                    Map<String, Object> result = Map.of("status", "submitted", "values", spec.validate(answers));
                    if (!saveConfig) {
                        completion.complete(result, null);
                        return;
                    }
                    JsonObject changes = StrictResourceJson.parse(answers, 4);
                    if (!game.queueOnOwner(() -> saveConfiguration(changes, result, completion))) {
                        completion.fail(new IllegalStateException("The script package was closed"));
                    }
                } catch (RuntimeException failure) {
                    completion.fail(failure);
                }
            });
            form = new ScriptHostResources.Resource() {
                @Override public boolean isClosed() { return local.isClosed(); }
                @Override public void close() { local.close(); }
            };
            game.hostResources.add(form);
        });
    }

    private void saveConfiguration(JsonObject changes, Map<String, Object> result, ScriptGame.Callback completion) {
        if (!game.isReady()) return;
        try {
            game.host().updateConfig(changes);
            completion.complete(result, null);
        } catch (RuntimeException failure) {
            completion.fail(failure);
        }
    }

    @Api public void overlay(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptOverlay overlay = new ScriptOverlay(game, ScriptUiClient.overlay());
            game.hostResources.add(overlay);
            return overlay;
        });
    }

    @Api public void panel(String name, ScriptValue definition, ScriptFunction done) throws ScriptException {
        ResourceLocation id = ScriptContentKind.BLOCK.id(game.packageName, name);
        ScriptPanel.Definition spec = ScriptPanel.Definition.parse(GameData.object(definition));
        game.call(done, () -> {
            game.runtime.requireClient();
            panels.values().removeIf(ScriptPanel::isClosed);
            if (panels.containsKey(id)) throw new IllegalArgumentException("Duplicate script panel: " + id);
            ScriptPanel.View view = ScriptPanelClient.open(spec,
                    action -> game.events().dispatch("ui.action", id.toString(),
                            Map.of("event", "ui.action", "id", id.toString(), "action", action)),
                    input -> {
                        Object value = spec.tree().inputValue(input);
                        if (value == null) return;
                        game.events().dispatch("ui.input", id.toString(), Map.of("event", "ui.input",
                                "id", id.toString(), "control", input.id(), "value", value));
                    });
            ScriptPanel panel = new ScriptPanel(game, id, spec, view);
            game.hostResources.add(panel);
            panels.put(id, panel);
            return panel;
        });
    }
}
