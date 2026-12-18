package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkJointDefinitionTest {

    private static final float HALF_PI = (float) Math.PI / 2f;

    @Test
    void legacyAndFreeTypesDefaultToInputStreamReference() {
        for (JointType type : new JointType[] {
                JointType.FREE_ROTATION, JointType.FIXED, JointType.LEGACY_EULER }) {
            JointDefinition joint = type == JointType.LEGACY_EULER
                    ? new JointDefinition("base", type, null, null, null, null, 0f, 0f,
                            new float[] { -1f, -1f, -1f }, new float[] { 1f, 1f, 1f }, 0f, null, null)
                    : new JointDefinition("base", type, null, null, null, null, 0f, 0f,
                            null, null, 0f, null, null);
            assertEquals(JointReference.INPUT, joint.reference(), type.name());
        }
        JointDefinition legacyHinge = new JointDefinition("arm", JointType.LEGACY_HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -HALF_PI, HALF_PI, null, null, 0f, null, null);
        JointDefinition legacyRotor = new JointDefinition("arm", JointType.LEGACY_ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, null, null);
        assertEquals(JointReference.INPUT, legacyHinge.reference());
        assertEquals(JointReference.INPUT, legacyRotor.reference());
    }

    @Test
    void mechanicalTypesDefaultToBindReference() {
        JointDefinition hinge = new JointDefinition("arm", JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f, null, null, 0f, null, null);
        JointDefinition rotor = new JointDefinition("arm", JointType.ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, null, null);
        JointDefinition swingTwist = new JointDefinition("arm", JointType.SWING_TWIST, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, -0.2f, 0.2f);
        JointDefinition prismatic = new JointDefinition("slide", JointType.PRISMATIC, null, null,
                new Vector3f(1f, 0f, 0f), null, -0.5f, 0.5f, null, null, 0f, null, null);
        assertEquals(JointReference.BIND, hinge.reference());
        assertEquals(JointReference.BIND, rotor.reference());
        assertEquals(JointReference.BIND, swingTwist.reference());
        assertEquals(JointReference.BIND, prismatic.reference());
    }

    @Test
    void explicitReferenceIsPreserved() {
        JointDefinition hinge = new JointDefinition("arm", JointType.HINGE, JointReference.INPUT, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f, null, null, 0f, null, null);
        assertEquals(JointReference.INPUT, hinge.reference());
    }

    @Test
    void defaultsFrameOrientationToIdentityAndKeepsAxisNull() {
        JointDefinition joint = IkTestFixtures.freeLink("base");
        assertEquals(0f, joint.frameOrientation().x, 0f);
        assertEquals(0f, joint.frameOrientation().y, 0f);
        assertEquals(0f, joint.frameOrientation().z, 0f);
        assertEquals(1f, joint.frameOrientation().w, 0f);
        assertNull(joint.axis());
        assertNull(joint.referenceDirection());
        assertNull(joint.legacyEulerMin());
        assertNull(joint.legacyEulerMax());
        assertNull(joint.twistMin());
        assertNull(joint.twistMax());
    }

    @Test
    void rejectsBlankOrNullRoleAndNullType() {
        assertThrows(IllegalArgumentException.class,
                () -> new JointDefinition(null, JointType.FREE_ROTATION, null, null, null, null,
                        0f, 0f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new JointDefinition("  ", JointType.FREE_ROTATION, null, null, null, null,
                        0f, 0f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new JointDefinition("arm", null, null, null, null, null,
                        0f, 0f, null, null, 0f, null, null));
    }

    @Test
    void rejectsNonFiniteOrInvertedScalarBounds() {
        assertThrows(IllegalArgumentException.class, () -> hinge(0f, -1f));
        assertThrows(IllegalArgumentException.class, () -> hinge(Float.NaN, 1f));
        assertThrows(IllegalArgumentException.class, () -> hinge(-1f, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> hinge(2f, 1f));
    }

    private static JointDefinition hinge(float min, float max) {
        return new JointDefinition("arm", JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), min, max, null, null, 0f, null, null);
    }

    @Test
    void hingeRequiresUnitAxisAndOrthogonalReferenceDirection() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.HINGE, null, null,
                null, new Vector3f(1f, 0f, 0f), -1f, 1f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.HINGE, null, null,
                new Vector3f(0f, 2f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), null, -1f, 1f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(0f, 1f, 0f), -1f, 1f, null, null, 0f, null, null));
    }

    @Test
    void prismaticUsesBlockBoundsAndAxisWithoutReferenceDirection() {
        JointDefinition prismatic = new JointDefinition("slide", JointType.PRISMATIC, null, null,
                new Vector3f(0f, 0f, 1f), null, -0.75f, 1.25f, null, null, 0f, null, null);
        assertEquals(-0.75f, prismatic.min(), 0f);
        assertEquals(1.25f, prismatic.max(), 0f);
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("slide", JointType.PRISMATIC, null, null,
                new Vector3f(0f, 0f, 0f), null, -0.75f, 1.25f, null, null, 0f, null, null));
    }

    @Test
    void freeRotationRejectsScalarBoundsAndEulerArrays() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FREE_ROTATION, null,
                null, null, null, -0.1f, 0.1f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FREE_ROTATION, null,
                null, null, null, 0f, 0f, new float[] { -1f, 0f, 0f }, new float[] { 1f, 0f, 0f }, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FIXED, null, null,
                null, null, 0f, 0f, new float[] { -1f }, new float[] { 1f }, 0f, null, null));
    }

    @Test
    void legacyEulerRequiresThreeFiniteOrderedAxes() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_EULER, null,
                null, null, null, 0f, 0f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_EULER, null,
                null, null, null, 0f, 0f, new float[] { -1f, 0f }, new float[] { 1f, 0f }, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_EULER, null,
                null, null, null, 0f, 0f, new float[] { 1f, 0f, 0f }, new float[] { -1f, 0f, 0f }, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_EULER, null,
                null, null, null, 0f, 0f, new float[] { -1f, Float.NaN, 0f }, new float[] { 1f, 1f, 1f }, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_EULER, null,
                null, null, null, 0f, 0f, new float[] { -1f, 0f, 0f }, null, 0f, null, null));
    }

    @Test
    void legacyHingeKeepsEulerBoundsAlongsideScalarLimits() {
        JointDefinition joint = new JointDefinition("arm", JointType.LEGACY_HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -HALF_PI, HALF_PI,
                new float[] { -HALF_PI, 0f, 0f }, new float[] { HALF_PI, 0f, 0f }, 0f, null, null);
        assertArrayEquals(new float[] { -HALF_PI, 0f, 0f }, joint.legacyEulerMin(), 0f);
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.LEGACY_HINGE, null,
                null, new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -HALF_PI, HALF_PI,
                new float[] { -HALF_PI, 0f }, new float[] { HALF_PI, 0f }, 0f, null, null));
    }

    @Test
    void rotorFamilyValidatesConeAndTwistFields() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, (float) Math.PI + 0.01f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.SWING_TWIST, null,
                null, new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, 0.4f, 0.1f));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.SWING_TWIST, null,
                null, new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, 0.1f, null));
        // ROTOR 不设独立 twist bounds
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.5f, -0.1f, 0.1f));
        // cone 只属于 rotor 家族
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FREE_ROTATION, null,
                null, null, null, 0f, 0f, null, null, 0.5f, null, null));
        // ROTOR 必须有轴
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.ROTOR, null, null,
                null, null, 0f, 0f, null, null, 0.5f, null, null));
    }

    @Test
    void rejectsNonUnitOrNonFiniteFrameOrientation() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.FREE_ROTATION, null,
                new Quaternionf(0.5f, 0f, 0f, 0f), null, null, 0f, 0f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("arm", JointType.FREE_ROTATION, null,
                new Quaternionf(Float.NaN, 0f, 0f, 1f), null, null, 0f, 0f, null, null, 0f, null, null));
    }

    @Test
    void legacyRotorAcceptsConeTwistAndEulerTogether() {
        JointDefinition joint = new JointDefinition("arm", JointType.LEGACY_ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f,
                new float[] { -1f, -0.5f, -0.25f }, new float[] { 1f, 0.5f, 0.25f },
                0.5f, -0.2f, 0.2f);
        assertEquals(JointType.LEGACY_ROTOR, joint.type());
        assertEquals(JointReference.INPUT, joint.reference());
        assertEquals(0.5f, joint.coneAngle(), 0f);
        assertEquals(-0.2f, joint.twistMin(), 0f);
        assertEquals(0.2f, joint.twistMax(), 0f);
        assertArrayEquals(new float[] { -1f, -0.5f, -0.25f }, joint.legacyEulerMin(), 0f);
    }

    @Test
    void freeRotationStillRejectsNonUnitAxisWhenGiven() {
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FREE_ROTATION, null,
                null, new Vector3f(0f, 3f, 0f), null, 0f, 0f, null, null, 0f, null, null));
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("base", JointType.FREE_ROTATION, null,
                null, null, new Vector3f(0f, 2f, 0f), 0f, 0f, null, null, 0f, null, null));
    }

    @Test
    void defensivelyCopiesMutableValuesBothDirections() {
        Quaternionf frame = new Quaternionf().rotateZ(0.5f);
        Vector3f axis = new Vector3f(0f, 1f, 0f);
        Vector3f reference = new Vector3f(1f, 0f, 0f);
        float[] eulerMin = { -1f, -0.5f, -0.25f };
        float[] eulerMax = { 1f, 0.5f, 0.25f };
        JointDefinition joint = new JointDefinition("arm", JointType.LEGACY_HINGE, null, frame, axis, reference,
                -HALF_PI, HALF_PI, eulerMin, eulerMax, 0f, null, null);
        Quaternionf expectedFrame = new Quaternionf(frame);

        frame.set(0f, 0f, 0f, 5f);
        axis.set(5f, 5f, 5f);
        reference.set(5f, 5f, 5f);
        eulerMin[0] = 99f;
        eulerMax[2] = 99f;

        assertEquals(expectedFrame.x, joint.frameOrientation().x, 0f);
        assertEquals(expectedFrame.w, joint.frameOrientation().w, 0f);
        assertEquals(new Vector3f(0f, 1f, 0f), joint.axis());
        assertEquals(new Vector3f(1f, 0f, 0f), joint.referenceDirection());
        assertEquals(-1f, joint.legacyEulerMin()[0], 0f);
        assertEquals(0.25f, joint.legacyEulerMax()[2], 0f);

        joint.axis().set(3f, 3f, 3f);
        joint.referenceDirection().set(3f, 3f, 3f);
        joint.legacyEulerMin()[1] = 42f;
        joint.legacyEulerMax()[1] = 42f;
        joint.frameOrientation().set(0f, 0f, 0f, 9f);

        assertEquals(new Vector3f(0f, 1f, 0f), joint.axis());
        assertEquals(new Vector3f(1f, 0f, 0f), joint.referenceDirection());
        assertEquals(-0.5f, joint.legacyEulerMin()[1], 0f);
        assertEquals(0.5f, joint.legacyEulerMax()[1], 0f);
        assertEquals(expectedFrame.w, joint.frameOrientation().w, 0f);
    }
}
