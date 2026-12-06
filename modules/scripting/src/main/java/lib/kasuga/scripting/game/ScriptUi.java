package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.game.client.ScriptUiClient;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;

import java.util.Map;

public final class ScriptUi implements ReusableScriptHandle {
    private final ScriptGame game;
    private ScriptHostResources.Resource form;

    ScriptUi(ScriptGame game) { this.game = game; }

    @Api public void form(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptFormDefinition spec = ScriptFormDefinition.parse(GameData.object(definition).toString());
        game.schedule(callback, completion -> {
            game.runtime.requireClient();
            if (form != null && !form.isClosed()) form.close();
            ScriptUiClient.LocalForm local = ScriptUiClient.open(spec, (cancelled, answers) -> {
                if (cancelled) completion.complete(Map.of("status", "cancelled"), null);
                else completion.complete(Map.of("status", "submitted", "values", spec.validate(answers)), null);
            });
            form = new ScriptHostResources.Resource() {
                @Override public boolean isClosed() { return local.isClosed(); }
                @Override public void close() { local.close(); }
            };
            game.hostResources.add(form);
        });
    }

    @Api public void overlay(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptOverlay overlay = new ScriptOverlay(game, ScriptUiClient.overlay());
            game.hostResources.add(overlay);
            return overlay;
        });
    }
}
