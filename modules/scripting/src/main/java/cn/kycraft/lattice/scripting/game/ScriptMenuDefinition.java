package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringUtil;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bounded component tree shared by the client and server for a native script menu.
 *
 * @param title menu title shown to the player
 * @param width menu width in GUI pixels
 * @param children ordered menu component tree
 * @param storageSize number of storage slots required by the menu
 * @param backend renderer selected for this menu
 * @param hasComposition whether the tree contains an LDLib Compose subtree
 * @param encoded original validated JSON used to construct this definition
 * @param progress current progress values indexed by progress component id
 * @param controls input controls indexed by their ids
 * @param actions button action ids declared in the component tree
 */
public record ScriptMenuDefinition(String title, int width, List<Node> children, int storageSize, Backend backend,
                                   boolean hasComposition, String encoded, Map<String, Float> progress,
                                   Map<String, Control> controls, Set<String> actions) {
    /** Maximum encoded menu definition size in characters. */
    public static final int MAX_LENGTH = 8192;
    static final int MAX_INPUT_LENGTH = 1024;

    /** Renderer used to create the native menu. */
    public enum Backend {
        /** Uses LDLib widgets and supports a Compose subtree. */
        LDLIB,
        /** Uses vanilla menu widgets and supports explicitly positioned inventory slots. */
        VANILLA
    }

    /** Base type of every renderable node in a menu component tree. */
    public sealed interface Node permits Group, Text, Button, ItemSlot, Progress, Composition, Control, Image, ItemIcon, Spacer {}

    /**
     * A row or column that lays out its child nodes in order.
     *
     * @param row true for a horizontal row; false for a vertical column
     * @param children nodes arranged by this group
     */
    public record Group(boolean row, List<Node> children) implements Node {}

    /**
     * Static text component.
     *
     * @param text text shown by the component
     */
    public record Text(String text) implements Node {}

    /**
     * Button that submits a menu action.
     *
     * @param id action id returned by the menu when selected
     * @param label text displayed on the button
     */
    public record Button(String id, String label) implements Node {}

    /**
     * Inventory slot included in the menu.
     *
     * @param player true for a player inventory slot; false for a menu storage slot
     * @param index slot index within the selected inventory
     * @param x horizontal GUI coordinate, or {@code -1} when positioned by the backend
     * @param y vertical GUI coordinate, or {@code -1} when positioned by the backend
     */
    public record ItemSlot(boolean player, int index, int x, int y) implements Node {
        /** Creates a slot whose position is assigned by the menu backend. */
        public ItemSlot(boolean player, int index) { this(player, index, -1, -1); }

        /**
         * Checks whether explicit GUI coordinates were supplied.
         *
         * @return true when both coordinates are non-negative
         */
        public boolean positioned() { return x >= 0 && y >= 0; }
    }

    /**
     * Progress indicator component.
     *
     * @param value progress fraction, normally between zero and one
     * @param width indicator width in GUI pixels
     * @param height indicator height in GUI pixels
     * @param id optional identifier used to update the progress value
     */
    public record Progress(float value, int width, int height, String id) implements Node {
        /** Creates a progress indicator without an update identifier. */
        public Progress(float value, int width, int height) { this(value, width, height, ""); }
    }

    /**
     * A subtree rendered by the LDLib Compose backend.
     *
     * @param children nodes rendered inside the Compose subtree
     */
    public record Composition(List<Node> children) implements Node {}

    /** Input types supported by a {@link Control}. */
    public enum ControlKind {
        /** Single-line text input. */
        TEXT,
        /** Boolean toggle input. */
        TOGGLE,
        /** Numeric input constrained to a stepped range. */
        SLIDER,
        /** Selection from a fixed list of choices. */
        CHOICE
    }

    /**
     * Interactive input component with a stable id and validated value rules.
     *
     * @param kind input type that determines value parsing
     * @param id control identifier used in input messages
     * @param label text shown beside the control
     * @param initial initial value encoded as text
     * @param choices allowed values for a choice control; empty for other kinds
     * @param minimum inclusive slider minimum
     * @param maximum inclusive slider maximum
     * @param step slider snapping interval
     * @param width control width in GUI pixels
     * @param maxLength maximum accepted text length for a text control
     */
    public record Control(ControlKind kind, String id, String label, String initial, List<String> choices,
                          double minimum, double maximum, double step, int width, int maxLength) implements Node {
        /**
         * Converts a slider value to its normalized, unclamped fraction.
         *
         * @param value numeric slider value
         * @return fraction relative to the configured minimum and maximum
         */
        public double sliderFraction(double value) {
            return (value - minimum) / (maximum - minimum);
        }

        /**
         * Converts a normalized fraction to a value snapped to the configured slider step.
         *
         * @param fraction normalized value; values outside zero through one are clamped
         * @return value within the slider range, aligned to its step
         */
        public double sliderValue(double fraction) {
            return snapSlider(Math.clamp(fraction, 0, 1) * (maximum - minimum) + minimum, minimum, maximum, step);
        }

        /**
         * Checks whether text satisfies this control's length and character rules.
         *
         * @param text submitted text
         * @return true when the text is accepted by this control
         */
        public boolean acceptsText(String text) {
            return text.length() <= maxLength && StringUtil.filterText(text).equals(text);
        }

        /**
         * Parses and validates an encoded input value for this control.
         *
         * @param encoded client-submitted value
         * @return a string, boolean, or number according to {@link #kind()}
         * @throws IllegalArgumentException if the value does not satisfy the control constraints
         */
        public Object value(String encoded) {
            return switch (kind) {
                case TEXT -> {
                    if (!acceptsText(encoded)) {
                        throw new IllegalArgumentException("Expected single-line text within maxLength");
                    }
                    yield encoded;
                }
                case TOGGLE -> {
                    if (!encoded.equals("true") && !encoded.equals("false")) {
                        throw new IllegalArgumentException("Toggle input must be true or false");
                    }
                    yield Boolean.parseBoolean(encoded);
                }
                case SLIDER -> {
                    double number;
                    try { number = Double.parseDouble(encoded); }
                    catch (NumberFormatException failure) { throw new IllegalArgumentException("Slider input must be numeric", failure); }
                    if (!Double.isFinite(number) || number < minimum || number > maximum) {
                        throw new IllegalArgumentException("Slider input is outside its declared range");
                    }
                    yield snapSlider(number, minimum, maximum, step);
                }
                case CHOICE -> {
                    if (!choices.contains(encoded)) throw new IllegalArgumentException("Choice input is not an option");
                    yield encoded;
                }
            };
        }
    }
    /**
     * Texture component.
     *
     * @param texture texture resource location
     * @param width rendered width in GUI pixels
     * @param height rendered height in GUI pixels
     */
    public record Image(ResourceLocation texture, int width, int height) implements Node {}

    /**
     * Item icon component.
     *
     * @param item item resource location
     * @param width rendered width in GUI pixels
     * @param height rendered height in GUI pixels
     */
    public record ItemIcon(ResourceLocation item, int width, int height) implements Node {}

    /**
     * Empty layout space.
     *
     * @param width horizontal space in GUI pixels
     * @param height vertical space in GUI pixels
     */
    public record Spacer(int width, int height) implements Node {}

    /**
     * Encoded value submitted for one control.
     *
     * @param id id of the declared control
     * @param value client-submitted value before control-specific parsing
     */
    public record ControlInput(String id, String value) {}

    private static double snapSlider(double value, double min, double max, double step) {
        if (value <= min) return min;
        if (value >= max) return max;
        double steps = (value - min) / step;
        if (steps >= 0x1.0p52) return value;
        return Math.clamp(min + Math.floor(steps + 0.5) * step, min, max);
    }

    /**
     * Decodes and validates an encoded menu definition.
     *
     * @param encoded JSON menu definition
     * @return validated component tree and derived menu metadata
     * @throws IllegalArgumentException if the JSON is malformed or violates menu limits
     */
    public static ScriptMenuDefinition decode(String encoded) {
        if (encoded.length() > MAX_LENGTH) throw new IllegalArgumentException("Script menu is too large");
        return parse(StrictResourceJson.object(StrictResourceJson.parse(encoded, 24)));
    }

    static ScriptMenuDefinition parse(JsonObject json) {
        String encoded = json.toString();
        if (encoded.length() > MAX_LENGTH) throw new IllegalArgumentException("Script menu is too large");
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(json);
        String title = text(fields.string("title", ""));
        int width = fields.integer("width", 176, 60, 320);
        Backend backend = switch (fields.string("backend", "ldlib")) {
            case "ldlib" -> Backend.LDLIB;
            case "vanilla" -> Backend.VANILLA;
            default -> throw new IllegalArgumentException("Unknown script menu backend");
        };
        Parser parser = new Parser(backend);
        List<Node> children = parser.nodes(fields.values().remove("children"), 1, false);
        fields.finish();
        for (ItemSlot slot : parser.slots) {
            if (slot.positioned() && slot.x() + ScriptNativeMenuLayout.SLOT_SIZE > width) {
                throw new IllegalArgumentException("Positioned slot exceeds the menu width");
            }
        }
        return new ScriptMenuDefinition(title, width, children, parser.storageSize, backend, parser.hasComposition, encoded,
                Collections.unmodifiableMap(parser.progress), Collections.unmodifiableMap(parser.controls), Set.copyOf(parser.buttons));
    }

    /** Validates network and local UI input against the declared control. */
    @Nullable Object inputValue(ControlInput input) {
        Control control = controls.get(input.id());
        if (control == null || input.value().length() > MAX_INPUT_LENGTH) return null;
        try {
            return control.value(input.value());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String text(String value) {
        if (value.length() > 128) throw new IllegalArgumentException("Menu text must be at most 128 characters");
        return value;
    }

    private static final class Parser {
        private final Backend backend;
        private final Set<String> buttons = new HashSet<>();
        private final List<ItemSlot> slots = new ArrayList<>();
        private final Set<String> slotIds = new HashSet<>();
        private final Map<String, Float> progress = new LinkedHashMap<>();
        private final Map<String, Control> controls = new LinkedHashMap<>();
        private int count;
        private int storageSize;
        private boolean hasComposition;

        private Parser(Backend backend) { this.backend = backend; }

        List<Node> nodes(JsonElement value, int depth, boolean composed) {
            if (value == null || !value.isJsonArray() || depth > 8) {
                throw new IllegalArgumentException("Expected menu children at depth 1–8");
            }
            List<Node> nodes = new ArrayList<>();
            for (JsonElement element : value.getAsJsonArray()) {
                if (++count > 128) throw new IllegalArgumentException("Up to 128 menu elements may be declared");
                ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(StrictResourceJson.object(element));
                String type = fields.string("type", "");
                Node node = switch (type) {
                    case "row", "column" -> new Group(type.equals("row"), nodes(fields.values().remove("children"), depth + 1, composed));
                    case "text" -> new Text(text(fields.string("text", "")));
                    case "button" -> button(fields);
                    case "progress" -> progress(fields);
                    case "text_field" -> control(fields, ControlKind.TEXT);
                    case "toggle" -> control(fields, ControlKind.TOGGLE);
                    case "slider" -> control(fields, ControlKind.SLIDER);
                    case "choice" -> control(fields, ControlKind.CHOICE);
                    case "image" -> image(fields);
                    case "item" -> item(fields);
                    case "spacer" -> new Spacer(fields.integer("width", 8, 0, 320), fields.integer("height", 8, 0, 512));
                    case "player_slot", "storage_slot" -> {
                        if (composed) throw new IllegalArgumentException("Inventory slots must be outside the Compose subtree");
                        yield slot(fields, type.equals("player_slot"));
                    }
                    case "compose" -> {
                        if (composed || backend != Backend.LDLIB) throw new IllegalArgumentException("Compose requires an LDLib menu and a non-composed parent");
                        hasComposition = true;
                        yield new Composition(nodes(fields.values().remove("children"), depth + 1, true));
                    }
                    default -> throw new IllegalArgumentException("Unknown menu element: " + type);
                };
                fields.finish();
                nodes.add(node);
            }
            return List.copyOf(nodes);
        }

        private Button button(ScriptContentDefinitions.Options fields) {
            String id = GameData.name(fields.string("id", ""));
            if (!buttons.add(id) || controls.containsKey(id)) throw new IllegalArgumentException("Duplicate menu action: " + id);
            return new Button(id, text(fields.string("label", id)));
        }

        private Control control(ScriptContentDefinitions.Options fields, ControlKind kind) {
            String id = GameData.name(fields.string("id", ""));
            String label = text(fields.string("label", id));
            int width = fields.integer("width", 120, 48, 320);
            if (buttons.contains(id) || controls.containsKey(id)) throw new IllegalArgumentException("Duplicate menu control: " + id);
            String initial;
            List<String> choices = List.of();
            double minimum = 0;
            double maximum = 1;
            double step = .01;
            int maxLength = 256;
            switch (kind) {
                case TEXT -> {
                    initial = fields.string("value", "");
                    maxLength = fields.integer("maxLength", 256, 1, MAX_INPUT_LENGTH);
                }
                case TOGGLE -> initial = Boolean.toString(fields.flag("value", false));
                case SLIDER -> {
                    minimum = fields.numberInRange("min", 0, -1_000_000, 1_000_000);
                    maximum = fields.numberInRange("max", 1, -1_000_000, 1_000_000);
                    if (minimum >= maximum) throw new IllegalArgumentException("Slider min must be less than max");
                    double span = maximum - minimum;
                    step = fields.numberInRange("step", Math.max(Double.MIN_VALUE, span / 100), Double.MIN_VALUE, span);
                    double value = fields.numberInRange("value", minimum, minimum, maximum);
                    initial = Double.toString(snapSlider(value, minimum, maximum, step));
                }
                case CHOICE -> {
                    JsonElement encodedChoices = fields.values().remove("options");
                    if (encodedChoices == null || !encodedChoices.isJsonArray() || encodedChoices.getAsJsonArray().isEmpty()
                            || encodedChoices.getAsJsonArray().size() > 64) {
                        throw new IllegalArgumentException("Choice requires 1–64 options");
                    }
                    List<String> parsed = new ArrayList<>();
                    for (JsonElement option : encodedChoices.getAsJsonArray()) {
                        if (!(option instanceof JsonPrimitive primitive) || !primitive.isString()) {
                            throw new IllegalArgumentException("Choice options must be strings");
                        }
                        String value = text(primitive.getAsString());
                        if (parsed.contains(value)) throw new IllegalArgumentException("Choice options must be unique");
                        parsed.add(value);
                    }
                    choices = List.copyOf(parsed);
                    initial = fields.string("value", choices.getFirst());
                    if (!choices.contains(initial)) throw new IllegalArgumentException("Choice value must match an option");
                }
                default -> throw new AssertionError(kind);
            }
            Control control = new Control(kind, id, label, initial, choices, minimum, maximum, step, width, maxLength);
            control.value(initial);
            controls.put(id, control);
            return control;
        }

        private Image image(ScriptContentDefinitions.Options fields) {
            return new Image(ResourceLocation.parse(fields.string("texture", "")),
                    fields.integer("width", 16, 1, 320), fields.integer("height", 16, 1, 512));
        }

        private ItemIcon item(ScriptContentDefinitions.Options fields) {
            return new ItemIcon(ResourceLocation.parse(fields.string("id", "")),
                    fields.integer("width", 16, 1, 64), fields.integer("height", 16, 1, 64));
        }

        private Progress progress(ScriptContentDefinitions.Options fields) {
            String id = fields.string("id", "");
            float value = fields.number("value", 0f, 0f, 1f);
            String normalized = id.isEmpty() ? "" : GameData.name(id);
            if (!normalized.isEmpty() && progress.putIfAbsent(normalized, value) != null) {
                throw new IllegalArgumentException("Duplicate menu progress id: " + id);
            }
            return new Progress(value, fields.integer("width", 80, 16, 240),
                    fields.integer("height", 8, 4, 32), normalized);
        }

        private ItemSlot slot(ScriptContentDefinitions.Options fields, boolean player) {
            int index = fields.integer("index", -1, 0, player ? 35 : 53);
            if (index < 0) throw new IllegalArgumentException("Menu slot requires an index");
            boolean positioned = fields.values().has("x") || fields.values().has("y");
            int x = fields.integer("x", -1, 0, 302);
            int y = fields.integer("y", -1, 0, 480);
            if ((x < 0) != (y < 0)) throw new IllegalArgumentException("Menu slot x and y must be specified together");
            if (positioned && backend != Backend.VANILLA) {
                throw new IllegalArgumentException("Positioned inventory slots require a vanilla menu");
            }
            ItemSlot slot = new ItemSlot(player, index, x, y);
            if (!slotIds.add((player ? "player:" : "storage:") + index)) {
                throw new IllegalArgumentException("Duplicate slot in menu: " + index);
            }
            slots.add(slot);
            if (!player) storageSize = Math.max(storageSize, index + 1);
            return slot;
        }
    }
}
