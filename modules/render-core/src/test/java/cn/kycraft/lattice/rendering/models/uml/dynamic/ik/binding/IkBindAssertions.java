package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

final class IkBindAssertions {

    private IkBindAssertions() {
    }

    static void assertFailure(IkBindResult result, IkDiagnostic.Code expected) {
        assertFalse(result.isSuccess());
        assertTrue(result.rig().isEmpty());
        assertFalse(result.diagnostics().isEmpty());
        assertEquals(expected, result.diagnostics().get(0).code());
        assertEquals(IkDiagnostic.Severity.ERROR, result.diagnostics().get(0).severity());
    }
}
