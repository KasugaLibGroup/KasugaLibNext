package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import static org.junit.jupiter.api.Assertions.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class SphericalJointModelTest {
    private static final DofAxisLimit FREE = new DofAxisLimit(DofState.FREE, 0f, 0f);
    private static final DofAxisLimit LOCKED = new DofAxisLimit(DofState.LOCKED, 0f, 0f);
    private static DofAxisLimit limited(float min, float max) { return new DofAxisLimit(DofState.LIMITED, min, max); }

    private static SphericalJointModel model(RotationDofLimits rotation) {
        return SphericalJointModel.from(new Transform().mul(new Quaternionf().rotationY(0.25f)),
                new JointDefinition("joint", JointType.FREE_ROTATION, null,
                        new Quaternionf().rotationXYZ(0.2f, -0.15f, 0.3f), null, null, 0f, 0f,
                        null, null, 0f, null, null, new JointDofLimits(rotation, null)));
    }

    @Test void bothEulerBranchesRespectLimitsIncludingYBeyondNinetyAndLockedAxes() {
        var model = model(new RotationDofLimits(limited(-0.6f, 0.7f), limited(-2.4f, 2.5f), LOCKED));
        for (Vector3f xyz : new Vector3f[] {new Vector3f(0.4f, 2.1f, 0f), new Vector3f(-0.6f, -2.4f, 0f),
                new Vector3f(0.7f, 2.5f, 0f), new Vector3f(0.2f, 0.4f, 0f)}) {
            var rotation = model.localRotation(xyz);
            assertTrue(model.isLegalLocalRotation(rotation, new Vector3f()), xyz.toString());
            Vector3f extracted = model.extractAngles(rotation, new Vector3f());
            assertEquals(xyz.x, extracted.x, 2e-6f);
            assertEquals(xyz.y, extracted.y, 2e-6f);
            assertEquals(0f, extracted.z, 2e-6f);
            assertRotation(rotation, model.localRotation(model.projectRotation(rotation, new Vector3f())));
        }
        assertFalse(model.isLegalLocalRotation(model.localRotation(new Vector3f(0.2f, 0.4f, 0.2f)), new Vector3f()));
        assertFalse(model.isLegalLocalRotation(model.localRotation(new Vector3f(0.9f, 0.4f, 0f)), new Vector3f()));
    }

    @Test void singularAndNearSingularExtractionIsDeterministicAndPreservesPosture() {
        var model = model(new RotationDofLimits(FREE, FREE, FREE));
        for (float y : new float[] {(float) (Math.PI / 2), -(float) (Math.PI / 2), 1.5707f, -1.5707f, 2.2f}) {
            Vector3f seed = new Vector3f(0.4f, y, -0.6f);
            var rotation = model.localRotation(seed);
            for (Vector3f reference : new Vector3f[] {new Vector3f(), seed}) {
                var first = model.projectRotation(rotation, reference);
                assertEquals(first, model.projectRotation(rotation, reference));
                assertRotation(rotation, model.localRotation(first));
                assertTrue(model.isLegalLocalRotation(rotation, reference));
            }
        }
    }

    @Test void singularExtractionFindsAnEquivalentInsideTheBoxWithoutClippingY() {
        float halfPi = (float) (Math.PI / 2);
        var model = model(new RotationDofLimits(limited(-0.5f, 0.5f), limited(-halfPi, halfPi), limited(-0.7f, 0.7f)));
        for (float y : new float[] {halfPi, -halfPi}) {
            Vector3f xyz = new Vector3f(0.5f, y, -0.7f);
            var rotation = model.localRotation(xyz);
            var projected = model.projectRotation(rotation, new Vector3f());
            assertEquals(y, projected.y, 2e-6f);
            assertTrue(model.isLegalLocalRotation(rotation, new Vector3f()));
            assertRotation(rotation, model.localRotation(projected));
        }
    }

    @Test void projectionHandlesIndependentBranchesBoundariesAndFreeWindings() {
        var model = model(new RotationDofLimits(limited(-0.5f, 0.6f), limited(-0.7f, 0.8f), FREE));
        Vector3f result = model.projectAngles(new Vector3f(2f, -2f, 8f), new Vector3f(0f, 0f, 8f));
        assertEquals(0.6f, result.x, 0f); assertEquals(-0.7f, result.y, 0f); assertEquals(8f, result.z, 0f);
        result = model.projectAngles(new Vector3f((float) (2 * Math.PI) + 0.3f,
                -(float) (2 * Math.PI) - 0.4f, 0.2f), new Vector3f());
        assertEquals(0.3f, result.x, 5e-7f); assertEquals(-0.4f, result.y, 5e-7f);
        var base = new Transform().translate(1, 2, 3).scale(2f, 2f, 2f).mul(new Quaternionf().rotationZYX(0.5f, 0.3f, -0.4f));
        var correction = model.correction(base, result);
        assertRotation(model.localRotation(result), base.getRotation().mul(correction.getRotation()).normalize());
        assertEquals(new Vector3f(), correction.getPosition());
    }

    private static void assertRotation(Quaternionf a, Quaternionf b) {
        assertEquals(0f, IkSo3.rotationVector(a, b, new Vector3f()).length(), 2e-5f);
    }
}
