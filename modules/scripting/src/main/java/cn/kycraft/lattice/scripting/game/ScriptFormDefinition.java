package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validated data used to build a script form and verify its submitted answers.
 *
 * @param title form title shown to the player
 * @param message optional explanatory text shown with the form
 * @param fields ordered form inputs and their initial values
 * @param actions buttons that can submit or cancel the form
 */
public record ScriptFormDefinition(String title, String message, List<Field> fields, List<Action> actions) {
    static final int MAX_LENGTH = 8192;

    /** Input shapes accepted by a form field. */
    public enum Kind {
        /** Single-line text input. */
        TEXT,
        /** Boolean toggle input. */
        TOGGLE,
        /** Selection from a fixed list of options. */
        CHOICE
    }

    /**
     * One validated input in the form.
     *
     * @param id stable identifier used to match submitted values
     * @param label text shown beside the input
     * @param kind input shape used to validate the submitted value
     * @param initial initial value; a string for text and choice fields, or a boolean for toggles
     * @param options allowed values for a choice field; empty for other field kinds
     * @param maxLength maximum text length for a text field; zero for other field kinds
     */
    public record Field(String id, String label, Kind kind, Object initial, List<String> options, int maxLength) {}

    /**
     * A form action button.
     *
     * @param id action identifier returned when the player selects the button
     * @param label text shown on the button
     * @param enabled whether the action can currently be selected
     */
    public record Action(String id, String label, boolean enabled) {}

    /**
     * Parses a form definition from JSON.
     *
     * @param json encoded form definition
     * @return validated form with its declared fields and actions
     * @throws IllegalArgumentException if the JSON is invalid or exceeds the form limits
     */
    public static ScriptFormDefinition parse(String json) {
        return parse(json, false);
    }

    /**
     * Parses a live form definition that explicitly includes its action buttons.
     *
     * @param json encoded live form definition
     * @return validated live form
     * @throws IllegalArgumentException if the JSON is invalid or exceeds the form limits
     */
    public static ScriptFormDefinition parseLive(String json) {
        return parse(json, true);
    }

    private static ScriptFormDefinition parse(String json, boolean live) {
        if (json.length() > MAX_LENGTH) throw new IllegalArgumentException("Form is too large");
        JsonObject form = StrictResourceJson.parse(json, 12);
        if (live) StrictResourceJson.fields(form, "title", "message", "fields", "actions");
        else StrictResourceJson.fields(form, "title", "message", "fields");
        String title = bounded(StrictResourceJson.string(form, "title"), 96);
        String message = bounded(StrictResourceJson.optional(form, "message", ""), 512);
        JsonArray fields = StrictResourceJson.array(form, "fields");
        if (fields.size() > 6) throw new IllegalArgumentException("A form supports up to six fields");

        List<Field> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement element : fields) {
            JsonObject field = StrictResourceJson.object(element);
            StrictResourceJson.fields(field, "id", "type", "label", "initial", "options", "max_length");
            String id = GameData.name(StrictResourceJson.string(field, "id"));
            if (!ids.add(id)) throw new IllegalArgumentException("Duplicate form field: " + id);
            String label = bounded(StrictResourceJson.optional(field, "label", id), 64);
            String type = StrictResourceJson.string(field, "type");
            result.add(switch (type) {
                case "text" -> text(id, label, field);
                case "toggle" -> new Field(id, label, Kind.TOGGLE,
                        field.has("initial") && bool(field.get("initial")), List.of(), 0);
                case "choice" -> choice(id, label, field);
                default -> throw new IllegalArgumentException("Unknown form field type: " + type);
            });
        }
        return new ScriptFormDefinition(title, message, List.copyOf(result), parseActions(form));
    }

    private static List<Action> parseActions(JsonObject form) {
        JsonArray actions = StrictResourceJson.array(form, "actions");
        if (actions.size() > 3) throw new IllegalArgumentException("A form supports up to three action buttons");
        List<Action> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement element : actions) {
            JsonObject action = StrictResourceJson.object(element);
            StrictResourceJson.fields(action, "id", "label", "enabled");
            String id = GameData.name(StrictResourceJson.string(action, "id"));
            if (!ids.add(id)) throw new IllegalArgumentException("Duplicate form action: " + id);
            String label = bounded(StrictResourceJson.optional(action, "label", id), 48);
            result.add(new Action(id, label, !action.has("enabled") || bool(action.get("enabled"))));
        }
        return List.copyOf(result);
    }

    boolean allows(String id) {
        for (Action action : actions) if (action.enabled() && action.id().equals(id)) return true;
        return false;
    }

    private static Field text(String id, String label, JsonObject field) {
        int maximum = 128;
        if (field.has("max_length")) {
            JsonElement value = field.get("max_length");
            if (!(value instanceof JsonPrimitive primitive) || !primitive.isNumber()) {
                throw new IllegalArgumentException("Text field limit must be an integer");
            }
            try {
                maximum = primitive.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException invalid) {
                throw new IllegalArgumentException("Text field limit must be an integer", invalid);
            }
            if (maximum < 1 || maximum > 512) throw new IllegalArgumentException("Text field limit must be 1–512");
        }
        String initial = bounded(StrictResourceJson.optional(field, "initial", ""), maximum);
        return new Field(id, label, Kind.TEXT, initial, List.of(), maximum);
    }

    private static Field choice(String id, String label, JsonObject field) {
        JsonArray rawOptions = StrictResourceJson.array(field, "options");
        if (rawOptions.isEmpty() || rawOptions.size() > 16) throw new IllegalArgumentException("Choice requires 1–16 options");
        List<String> options = new ArrayList<>();
        for (JsonElement option : rawOptions) {
            String value = string(option, 64);
            if (value.isEmpty() || options.contains(value)) throw new IllegalArgumentException("Invalid or duplicate choice: " + value);
            options.add(value);
        }
        String initial = StrictResourceJson.optional(field, "initial", options.getFirst());
        if (!options.contains(initial)) throw new IllegalArgumentException("Unknown initial choice: " + initial);
        return new Field(id, label, Kind.CHOICE, initial, List.copyOf(options), 0);
    }

    Map<String, Object> validate(String answers) {
        JsonObject response = StrictResourceJson.parse(answers, 4);
        if (response.size() != fields.size()) throw new IllegalArgumentException("Form answer fields do not match");
        Map<String, Object> values = new LinkedHashMap<>();
        for (Field field : fields) {
            values.put(field.id(), validate(field, response.get(field.id())));
        }
        return values;
    }

    ScriptFormDefinition initialValues(JsonObject values) {
        List<Field> initialized = new ArrayList<>();
        for (Field field : fields) {
            JsonElement value = values.get(field.id());
            if (value != null) {
                try {
                    initialized.add(new Field(field.id(), field.label(), field.kind(), validate(field, value),
                            field.options(), field.maxLength()));
                    continue;
                } catch (IllegalArgumentException ignored) {
                    // Earlier configuration versions can contain a field with a different shape.
                }
            }
            initialized.add(field);
        }
        return new ScriptFormDefinition(title, message, List.copyOf(initialized), actions);
    }

    private static Object validate(Field field, JsonElement value) {
        return switch (field.kind()) {
            case TEXT -> string(value, field.maxLength());
            case TOGGLE -> bool(value);
            case CHOICE -> {
                String selected = string(value, 64);
                if (!field.options().contains(selected)) throw new IllegalArgumentException("Unknown choice: " + selected);
                yield selected;
            }
        };
    }

    private static String string(JsonElement value, int length) {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isString()) {
            throw new IllegalArgumentException("Expected form text");
        }
        return bounded(primitive.getAsString(), length);
    }

    private static String bounded(String value, int length) {
        if (value.length() > length) throw new IllegalArgumentException("Form text is too long");
        return value;
    }

    private static boolean bool(JsonElement value) {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isBoolean()) {
            throw new IllegalArgumentException("Expected a form boolean");
        }
        return primitive.getAsBoolean();
    }
}
