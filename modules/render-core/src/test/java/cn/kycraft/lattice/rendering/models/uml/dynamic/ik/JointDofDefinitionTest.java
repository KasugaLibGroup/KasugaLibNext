package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import static org.junit.jupiter.api.Assertions.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class JointDofDefinitionTest {
    @Test void prismaticPresetRetainsItsAxisButAddsNoRotationVariable() {
        var joint = new JointDefinition("j", JointType.PRISMATIC, null, null,
                new Vector3f(0, 1, 0), null, 0f, 2f, null, null, 0f, null, null);
        assertEquals(1, joint.resolveDof().activeCount());
        assertEquals(0, joint.resolveDof().rotationCount());
        assertEquals(new Vector3f(0, 1, 0), joint.resolveDof().axes().get(0).boneLocalAxis());
        assertEquals(2f, joint.resolveDof().axes().get(0).max());
    }

    @Test void directConstructionEnforcesCanonicalLimitsAndBindReference() {
        var locked = new DofAxisLimit(DofState.LOCKED, 0f, 0f);
        var free = new DofAxisLimit(DofState.FREE, 0f, 0f);
        var limits = new JointDofLimits(new RotationDofLimits(locked, locked, free), null);
        var joint = joint(null, new Quaternionf().rotateY(0.5f), limits);
        assertEquals(JointReference.BIND, joint.reference());
        assertEquals(JointReference.INPUT, new JointDefinition("j", JointType.FREE_ROTATION, null, null,
                null, null, 0f, 0f, null, null, 0f, null, null).reference());
        assertThrows(IllegalArgumentException.class, () -> joint(JointReference.INPUT, null, limits));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(null, 0f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.LIMITED, 0f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.LIMITED, 1f, 2f));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.LIMITED, -2f, -1f));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.LIMITED, -1f, Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.FREE, 0f, 1f));
        assertThrows(IllegalArgumentException.class, () -> new DofAxisLimit(DofState.LOCKED, -1f, 0f));
        var wide = new DofAxisLimit(DofState.LIMITED, -4f, 4f);
        assertThrows(IllegalArgumentException.class, () -> new RotationDofLimits(wide, locked, locked));
        assertDoesNotThrow(() -> new TranslationDofLimits(wide, locked, free));
        assertThrows(IllegalArgumentException.class, () -> new JointDofLimits(null, null));
        Vector3f axis = joint.resolveDof().axes().get(0).boneLocalAxis();
        assertEquals(new Quaternionf().rotateY(0.5f).transform(new Vector3f(0, 0, 1)), axis);
        axis.zero();
        assertTrue(joint.resolveDof().axes().get(0).boneLocalAxis().length() > 0.99f);
        var resolved = joint.resolveDof();
        resolved.axes().get(0).boneLocalAxis().zero();
        assertTrue(resolved.axes().get(0).boneLocalAxis().length() > 0.99f);
        assertThrows(UnsupportedOperationException.class, () -> resolved.axes().clear());
    }

    private static JointDefinition joint(JointReference reference, Quaternionf frame, JointDofLimits limits) {
        return new JointDefinition("j", JointType.FREE_ROTATION, reference, frame, null, null,
                0f, 0f, null, null, 0f, null, null, limits);
    }
}
