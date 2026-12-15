package cn.kycraft.lattice.scripting.game;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScriptFormDefinitionTest {
    private static final String FORM = """
            {"title":"Preferences","fields":[
                {"id":"name","type":"text","max_length":8},
                {"id":"alerts","type":"toggle","initial":true},
                {"id":"side","type":"choice","options":["north","south"],"initial":"south"}
            ]}
            """;

    @Test
    void validatesClientAnswersAgainstTheServerDefinition() {
        ScriptFormDefinition form = ScriptFormDefinition.parse(FORM);
        assertEquals(Map.of("name", "Lattice", "alerts", false, "side", "north"),
                form.validate("{\"name\":\"Lattice\",\"alerts\":false,\"side\":\"north\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> form.validate("{\"name\":\"Lattice\",\"alerts\":true,\"side\":\"west\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> form.validate("{\"name\":\"012345678\",\"alerts\":true,\"side\":\"north\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> form.validate("{\"name\":\"Lattice\",\"alerts\":\"true\",\"side\":\"north\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> form.validate("{\"name\":\"Lattice\",\"alerts\":true,\"side\":\"north\",\"unknown\":0}"));
        assertThrows(IllegalArgumentException.class,
                () -> form.validate("{\"name\":\"Lattice\",\"alerts\":true,\"side\":\"north\",\"side\":\"south\"}"));
    }

    @Test
    void checksChoiceDefaultsAndFieldUniqueness() {
        ScriptFormDefinition form = ScriptFormDefinition.parse(FORM);
        assertEquals("south", form.fields().get(2).initial());
        assertThrows(IllegalArgumentException.class, () -> ScriptFormDefinition.parse(FORM.replace("\"south\"}", "\"west\"}")));
        assertThrows(IllegalArgumentException.class, () -> ScriptFormDefinition.parse(FORM.replace("\"id\":\"alerts\"", "\"id\":\"name\"")));
    }
}
