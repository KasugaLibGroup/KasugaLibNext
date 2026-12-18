package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkDiamondDefinitionTest {

    @Test
    void storesLegacyClosureSettings() {
        DiamondDefinition diamond = new DiamondDefinition("legs", "support", "support_b", 16, 0.000625f);
        assertEquals("legs", diamond.id());
        assertEquals("support", diamond.firstChainId());
        assertEquals("support_b", diamond.secondChainId());
        assertEquals(16, diamond.iterations());
        assertEquals(0.000625f, diamond.tolerance(), 0f);
    }

    @Test
    void rejectsBlankIdentifiers() {
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition(" ", "support", "support_b", 16, 0.001f));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", null, "support_b", 16, 0.001f));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "", 16, 0.001f));
    }

    @Test
    void rejectsNonPositiveIterations() {
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", 0, 0.001f));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", -4, 0.001f));
    }

    @Test
    void rejectsNonPositiveOrNonFiniteTolerance() {
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", 16, 0f));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", 16, -0.001f));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", 16, Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new DiamondDefinition("legs", "support", "support_b", 16, Float.POSITIVE_INFINITY));
    }
}
