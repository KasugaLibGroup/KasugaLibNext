package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ScriptMenuDefinitionTest {
    @Test
    void validatesAndNormalizesEachInputType() {
        ScriptMenuDefinition definition = ScriptMenuDefinition.decode("""
                {"children":[
                  {"type":"text_field","id":"name","maxLength":3},
                  {"type":"toggle","id":"enabled"},
                  {"type":"slider","id":"level","min":1,"max":6,"step":2,"value":4},
                  {"type":"choice","id":"color","options":["red","blue"]}
                ]}
                """);
        assertEquals("5.0", definition.controls().get("level").initial());
        assertEquals("炉子", value(definition, "name", "炉子"));
        assertEquals(Boolean.FALSE, value(definition, "enabled", "false"));
        assertEquals(3d, value(definition, "level", "2.2"));
        assertEquals(6d, value(definition, "level", "6"));
        assertEquals("blue", value(definition, "color", "blue"));
        assertNull(value(definition, "name", "long"));
        assertNull(value(definition, "name", "\n"));
        assertNull(value(definition, "enabled", "False"));
        assertNull(value(definition, "level", "NaN"));
        assertNull(value(definition, "level", "7"));
        assertNull(value(definition, "color", "orange"));
        assertNull(value(definition, "unknown", "false"));
    }

    @Test
    void placesAbsoluteSlotsWithoutAddingSpaceToFlowLayout() {
        ScriptMenuDefinition definition = ScriptMenuDefinition.decode("""
                {"backend":"vanilla","title":"Inventory","children":[
                  {"type":"row","children":[{"type":"column","children":[
                    {"type":"storage_slot","index":2,"x":120,"y":70}
                  ]},{"type":"text","text":"Name"}]},
                  {"type":"player_slot","index":1}
                ]}
                """);
        ScriptNativeMenuLayout layout = ScriptNativeMenuLayout.of(definition);
        assertEquals(3, definition.storageSize());
        assertEquals(120, layout.cells().get(0).x());
        assertEquals(70, layout.cells().get(0).y());
        assertEquals(8, layout.cells().get(1).x());
        assertEquals(22, layout.cells().get(1).y());
        assertEquals(96, layout.height());
    }

    @Test
    void restrictsBackendSpecificNodesAndDuplicateIds() {
        assertThrows(IllegalArgumentException.class, () -> ScriptMenuDefinition.decode("""
                {"children":[{"type":"player_slot","index":0,"x":10,"y":10}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> ScriptMenuDefinition.decode("""
                {"children":[{"type":"compose","children":[{"type":"player_slot","index":0}]}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> ScriptMenuDefinition.decode("""
                {"children":[{"type":"button","id":"save"},{"type":"toggle","id":"save"}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> ScriptPanel.Definition.parse(JsonParser.parseString("""
                {"mode":"hud","children":[{"type":"text_field","id":"field"}]}
                """).getAsJsonObject()));
    }

    private static Object value(ScriptMenuDefinition definition, String id, String value) {
        return definition.inputValue(new ScriptMenuDefinition.ControlInput(id, value));
    }
}
