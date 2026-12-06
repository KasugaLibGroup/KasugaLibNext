package lib.kasuga.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lib.kasuga.core.resource.routing.StrictResourceJson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A bounded component tree shared by both ends of a native script menu. */
public record ScriptMenuDefinition(String title, int width, List<Node> children, int storageSize, String encoded) {
    public static final int MAX_LENGTH = 8192;

    public sealed interface Node permits Group, Text, Button, ItemSlot {}
    public record Group(boolean row, List<Node> children) implements Node {}
    public record Text(String text) implements Node {}
    public record Button(String id, String label) implements Node {}
    public record ItemSlot(boolean player, int index) implements Node {}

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
        Parser parser = new Parser();
        List<Node> children = parser.nodes(fields.values().remove("children"), 1);
        fields.finish();
        return new ScriptMenuDefinition(title, width, children, parser.storageSize, encoded);
    }

    private static String text(String value) {
        if (value.length() > 128) throw new IllegalArgumentException("Menu text must be at most 128 characters");
        return value;
    }

    private static final class Parser {
        private final Set<String> buttons = new HashSet<>();
        private final Set<ItemSlot> slots = new HashSet<>();
        private int count;
        private int storageSize;

        List<Node> nodes(JsonElement value, int depth) {
            if (value == null || !value.isJsonArray() || depth > 8) {
                throw new IllegalArgumentException("Expected menu children at depth 1–8");
            }
            List<Node> nodes = new ArrayList<>();
            for (JsonElement element : value.getAsJsonArray()) {
                if (++count > 128) throw new IllegalArgumentException("Up to 128 menu elements may be declared");
                ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(StrictResourceJson.object(element));
                String type = fields.string("type", "");
                Node node = switch (type) {
                    case "row", "column" -> new Group(type.equals("row"), nodes(fields.values().remove("children"), depth + 1));
                    case "text" -> new Text(text(fields.string("text", "")));
                    case "button" -> button(fields);
                    case "player_slot", "storage_slot" -> slot(fields, type.equals("player_slot"));
                    default -> throw new IllegalArgumentException("Unknown menu element: " + type);
                };
                fields.finish();
                nodes.add(node);
            }
            return List.copyOf(nodes);
        }

        private Button button(ScriptContentDefinitions.Options fields) {
            String id = GameData.name(fields.string("id", ""));
            if (!buttons.add(id)) throw new IllegalArgumentException("Duplicate menu action: " + id);
            return new Button(id, text(fields.string("label", id)));
        }

        private ItemSlot slot(ScriptContentDefinitions.Options fields, boolean player) {
            int index = fields.integer("index", -1, 0, player ? 35 : 53);
            if (index < 0) throw new IllegalArgumentException("Menu slot requires an index");
            ItemSlot slot = new ItemSlot(player, index);
            if (!slots.add(slot)) throw new IllegalArgumentException("Duplicate slot in menu: " + index);
            if (!player) storageSize = Math.max(storageSize, index + 1);
            return slot;
        }
    }
}
