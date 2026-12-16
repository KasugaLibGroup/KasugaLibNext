package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Shared SO(3) log: finite inputs, q/-q, small angles and the near-pi branch. */
class IkSo3Test {

    @Test
    void smallAngleIsNotLostToFloatScalarRounding() {
        Quaternionf identity = new Quaternionf();
        Quaternionf goal = new Quaternionf().rotationAxis(2.0e-4f, new Vector3f(0f, 0f, 1f));
        Vector3f rotation = IkSo3.rotationVector(goal, identity, new Vector3f());
        assertEquals(2.0e-4f, rotation.z, 1.0e-7f);
        assertEquals(0f, rotation.x, 1.0e-9f);
        assertEquals(0f, rotation.y, 1.0e-9f);
        assertEquals(2.0e-4f, IkSo3.angle(goal, identity), 1.0e-7f);
    }

    @Test
    void qAndNegativeQDescribeTheSameRotation() {
        Quaternionf goal = new Quaternionf().rotationXYZ(0.3f, -0.2f, 0.5f);
        Quaternionf current = new Quaternionf().rotationXYZ(-0.1f, 0.4f, -0.2f);
        Quaternionf negated = new Quaternionf(-current.x, -current.y, -current.z, -current.w);
        Vector3f first = IkSo3.rotationVector(goal, current, new Vector3f());
        Vector3f second = IkSo3.rotationVector(goal, negated, new Vector3f());
        assertEquals(first.x, second.x, 1.0e-6f);
        assertEquals(first.y, second.y, 1.0e-6f);
        assertEquals(first.z, second.z, 1.0e-6f);
    }

    @Test
    void nearPiStaysFiniteAndShortest() {
        Quaternionf identity = new Quaternionf();
        Quaternionf goal = new Quaternionf().rotationAxis((float) Math.PI - 1.0e-3f,
                new Vector3f(1f, 2f, -1f).normalize());
        Vector3f rotation = IkSo3.rotationVector(goal, identity, new Vector3f());
        assertTrue(rotation.isFinite());
        assertEquals(Math.PI - 1.0e-3, new Vector3f(rotation).length(), 1.0e-4);
        Vector3f axis = new Vector3f(1f, 2f, -1f).normalize();
        float magnitude = (float) (Math.PI - 1.0e-3);
        assertEquals(axis.x * magnitude, rotation.x, 1.0e-4f);
        assertEquals(axis.y * magnitude, rotation.y, 1.0e-4f);
        assertEquals(axis.z * magnitude, rotation.z, 1.0e-4f);
    }

    @Test
    void invalidQuaternionsAreRejected() {
        Quaternionf zero = new Quaternionf(0f, 0f, 0f, 0f);
        Quaternionf nan = new Quaternionf(Float.NaN, 0f, 0f, 1f);
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(zero, new Quaternionf(), new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(new Quaternionf(), zero, new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(nan, new Quaternionf(), new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(null, new Quaternionf(), new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(new Quaternionf(), new Quaternionf(), null));
    }

    @Test
    void nullArgumentsUseTheDeclaredIllegalArgumentExceptionContract() {
        Quaternionf identity = new Quaternionf();
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(null, identity, new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(identity, null, new Vector3f()));
        assertThrows(IllegalArgumentException.class,
                () -> IkSo3.rotationVector(identity, identity, null));
        assertThrows(IllegalArgumentException.class, () -> IkSo3.angle(null, identity));
        assertThrows(IllegalArgumentException.class, () -> IkSo3.angle(identity, null));
    }
}
