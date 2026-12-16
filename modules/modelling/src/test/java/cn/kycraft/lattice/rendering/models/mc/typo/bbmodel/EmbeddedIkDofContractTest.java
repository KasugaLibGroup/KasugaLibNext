package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import org.junit.jupiter.api.Test;

/** Unmodified shipped exports continue to parse in the sole format. */
class EmbeddedIkDofContractTest {
    @Test void threeEmbeddedFixturesKeepTheirPresetsAndScales() throws Exception {
        for (String name : new String[] {"embedded_ik", "embedded_six_hinge_ik", "ik-six-hinge"}) {
            try (var stream = getClass().getResourceAsStream("/models/" + name + ".bbmodel")) {
                assertNotNull(stream, name);
                var input = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                var raw = input.getAsJsonObject("lattice").getAsJsonObject("ik").getAsJsonObject("asset");
                var parsed = IkAssetParser.parse(raw.toString());
                assertTrue(parsed.isSuccess(), parsed.diagnostics().toString());
                var definition = parsed.definition().orElseThrow();
                assertEquals(1, definition.formatVersion());
                for (var chain : definition.chains()) {
                    assertTrue(chain.links().stream().allMatch(joint -> joint.dof() == null));
                    int n = chain.links().stream().mapToInt(joint -> joint.resolveDof().activeCount()).sum();
                    assertEquals(6, n, name);
                    if (chain.solver().algorithm().equals("lattice:dls")) {
                        assertEquals(chain.links().size(), n, name);
                        assertEquals(n, chain.solver().variableScales().length);
                    } else {
                        assertEquals(2, chain.links().size());
                        assertEquals(0, chain.solver().variableScales().length);
                    }
                }
            }
        }
    }
}
