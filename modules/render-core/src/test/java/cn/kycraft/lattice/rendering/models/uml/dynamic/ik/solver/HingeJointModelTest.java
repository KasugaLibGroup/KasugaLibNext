package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class HingeJointModelTest {

    private static final float EPS = 1.0e-5f;

    private static JointDefinition hinge(Vector3f axis, Vector3f reference, Quaternionf frame,
            float min, float max) {
        return new JointDefinition("arm", JointType.HINGE, JointReference.BIND, frame, axis, reference,
                min, max, null, null, 0f, null, null);
    }

    private static JointDefinition hinge(Vector3f axis, Vector3f reference, float min, float max) {
        return hinge(axis, reference, new Quaternionf(), min, max);
    }

    private static Transform bind(Quaternionf rotation) {
        return new Transform().translate(1f, 2f, 3f).mul(rotation).scale(2f, 2f, 2f);
    }

    private static float rotationDistance(Quaternionf first, Quaternionf second) {
        Quaternionf relative = new Quaternionf(first).mul(new Quaternionf(second).conjugate()).normalize();
        return 2f * (float) Math.acos(Math.clamp(Math.abs(relative.w), 0f, 1f));
    }

    @Test
    void hardLimitsSelectTheLegalEquivalentBranchBeforeClamping() {
        Transform bind = bind(new Quaternionf().rotationXYZ(0.1f, 0.2f, -0.1f));
        HingeJointModel wide = HingeJointModel.from(bind,
                hinge(new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), 3f, 4f));

        assertEquals(3.5f, wide.projectRotation(wide.localRotation(3.5f), 0f), 1.0e-5f,
                "an equivalent +2*pi branch inside [3,4] must not be clamped to a principal-range wall");
        assertEquals(4.0f, wide.projectRotation(wide.localRotation(4.5f), 0f), 1.0e-5f,
                "an angle above the upper limit keeps its nearest equivalent and clamps to max");

        HingeJointModel narrow = HingeJointModel.from(bind,
                hinge(new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -0.5f, 0.5f));
        assertEquals(0.5f, narrow.projectAngle(1.4f, 0f), 1.0e-5f);
        assertEquals(-0.5f, narrow.projectAngle(-1.4f, 0f), 1.0e-5f);
        assertTrue(narrow.isLegalLocalRotation(narrow.localRotation(0.4f), 0f));
        assertTrue(!narrow.isLegalLocalRotation(narrow.localRotation(0.7f), 0f));
    }

    @Test
    void correctionLeavesAuthoredTranslationAndPositiveUniformScaleIntact() {
        Transform base = new Transform().translate(1f, 2f, 3f)
                .mul(new Quaternionf().rotationXYZ(0.2f, 0.5f, -0.3f))
                .scale(2.5f, 2.5f, 2.5f);
        HingeJointModel model = HingeJointModel.from(base,
                hinge(new Vector3f(1f, 0f, 0f), new Vector3f(0f, 1f, 0f), -1f, 1f));

        Transform correction = model.correction(base, 0.6f);
        Transform composed = base.copy().mul(correction);
        assertEquals(1f, composed.getPosition().x, 1.0e-6f);
        assertEquals(2f, composed.getPosition().y, 1.0e-6f);
        assertEquals(3f, composed.getPosition().z, 1.0e-6f);
        assertEquals(0f, rotationDistance(model.localRotation(0.6f), composed.getRotation()), 1.0e-5f);

        Vector3f x = new Vector3f(composed.transform().m00(), composed.transform().m10(),
                composed.transform().m20());
        Vector3f y = new Vector3f(composed.transform().m01(), composed.transform().m11(),
                composed.transform().m21());
        Vector3f z = new Vector3f(composed.transform().m02(), composed.transform().m12(),
                composed.transform().m22());
        assertEquals(6.25f, x.lengthSquared(), 1.0e-4f);
        assertEquals(6.25f, y.lengthSquared(), 1.0e-4f);
        assertEquals(6.25f, z.lengthSquared(), 1.0e-4f);
        assertEquals(0f, x.dot(y), 1.0e-4f);
    }

    @Test
    void offAxisRotationIsNotPureAndInvalidBindGeometryIsRejected() {
        Transform bind = new Transform();
        HingeJointModel model = HingeJointModel.from(bind,
                hinge(new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f));
        Quaternionf offAxis = new Quaternionf().rotationAxis(0.2f, new Vector3f(1f, 0f, 0f));
        assertTrue(!model.isPureLocalRotation(offAxis, 0f), "off-axis rotation is not a hinge DOF");
        assertTrue(!model.isLegalLocalRotation(offAxis, 0f), "off-axis rotation must not be accepted");

        JointDefinition inputReference = new JointDefinition("arm", JointType.HINGE,
                JointReference.INPUT, null, new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                -1f, 1f, null, null, 0f, null, null);
        assertThrows(IllegalArgumentException.class, () -> HingeJointModel.from(bind, inputReference));

        Transform nonUniform = new Transform().scale(2f, 1f, 1f);
        Transform shear = new Transform();
        shear.transform().m01(0.5f);
        Transform reflection = new Transform().scale(-2f, 2f, 2f);
        Transform projective = new Transform();
        projective.transform().m03(0.5f);
        Transform nonFinite = new Transform();
        nonFinite.transform().m00(Float.NaN);
        assertTrue(HingeJointModel.supportsLocalTransform(
                new Transform().translate(1f, 2f, 3f).scale(0.01f, 0.01f, 0.01f)),
                "a tiny but positive uniform scale is still supported");
        for (Transform invalid : new Transform[] { nonUniform, shear, reflection, projective, nonFinite }) {
            assertTrue(!HingeJointModel.supportsLocalTransform(invalid),
                    "unsupported geometry must be rejected before constructing a hinge model");
            assertThrows(IllegalArgumentException.class,
                    () -> HingeJointModel.from(invalid, hinge(new Vector3f(0f, 1f, 0f),
                            new Vector3f(1f, 0f, 0f), -1f, 1f)));
        }
    }

    @Test
    void rejectsOverflowedGeometryAndInvalidModelInputs() {
        Transform overflowedLengths = new Transform();
        overflowedLengths.transform().m00(1.0e30f);
        overflowedLengths.transform().m11(1.0e30f);
        overflowedLengths.transform().m22(1.0e30f);
        assertFalse(HingeJointModel.supportsLocalTransform(overflowedLengths),
                "finite matrix components must not hide overflowed squared basis lengths");

        Transform overflowedDeterminant = new Transform();
        overflowedDeterminant.transform().m00(1.0e13f);
        overflowedDeterminant.transform().m11(1.0e13f);
        overflowedDeterminant.transform().m22(1.0e13f);
        assertFalse(HingeJointModel.supportsLocalTransform(overflowedDeterminant),
                "finite squared lengths must not hide an overflowed determinant");

        Matrix3f nonFiniteNormal = new Matrix3f();
        nonFiniteNormal.m00(Float.NaN);
        assertFalse(HingeJointModel.supportsLocalTransform(new Transform(new Matrix4f(), nonFiniteNormal)),
                "a non-finite normal cache must be rejected");

        HingeJointModel model = HingeJointModel.from(new Transform(),
                hinge(new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f));
        assertThrows(IllegalArgumentException.class, () -> model.localRotation(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> model.localRotation(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> model.extractAngle(new Quaternionf(0f, 0f, 0f, 0f), 0f));
        assertThrows(IllegalArgumentException.class,
                () -> model.extractAngle(new Quaternionf(Float.NaN, 0f, 0f, 1f), 0f));
        assertThrows(IllegalArgumentException.class,
                () -> model.extractAngle(new Quaternionf(0f, 0f, 0f, Float.POSITIVE_INFINITY), 0f));
        assertThrows(IllegalArgumentException.class,
                () -> model.extractAngle(new Quaternionf(1.0e30f, 0f, 0f, 1.0e30f), 0f));
        assertThrows(IllegalArgumentException.class,
                () -> model.correction(new Transform(), Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> model.correction(new Transform(), Float.NEGATIVE_INFINITY));
    }

    @Test
    void declaredFrameAndReferenceDefineTheZeroAngleAndBranchNearTheSeed() {
        Transform bind = bind(new Quaternionf().rotationXYZ(0.3f, -0.4f, 0.2f));
        Quaternionf frame = new Quaternionf().rotationAxis(0.7f, new Vector3f(0f, 0f, 1f));
        Vector3f axis = new Vector3f(0f, 1f, 0f);
        HingeJointModel model = HingeJointModel.from(bind,
                hinge(axis, new Vector3f(1f, 0f, 0f), frame, (float) -Math.PI, (float) Math.PI));

        Quaternionf expected = new Quaternionf(bind.getRotation())
                .mul(frame)
                .mul(new Quaternionf().rotationAxis(0.8f, axis))
                .mul(new Quaternionf(frame).conjugate());
        assertEquals(0f, rotationDistance(expected, model.localRotation(0.8f)), EPS,
                "frameOrientation must sit between bind and the scalar axis rotation");
        assertEquals(0.8f, model.extractAngle(model.localRotation(0.8f), 0f), 1.0e-5f,
                "referenceDirection must recover the declared scalar angle");
        Quaternionf signed = model.localRotation(0.8f);
        assertEquals(0.8f, model.extractAngle(new Quaternionf(-signed.x, -signed.y, -signed.z, -signed.w), 0f),
                1.0e-5f, "q and -q describe the same rotation");

        float beyondPi = 4.0f;
        Quaternionf localBeyondPi = model.localRotation(beyondPi);
        assertEquals(beyondPi, model.extractAngle(localBeyondPi, beyondPi), 1.0e-5f,
                "an equivalent branch near the seed must be preserved");
        assertEquals(beyondPi - (float) (Math.PI * 2.0), model.extractAngle(localBeyondPi, 0f), 1.0e-5f,
                "without a near seed the shortest equivalent angle is used");
    }

    @Test
    void qZeroIsBindAndQuarterTurnsMatchKnownAxisMatrices() {
        Transform bind = bind(new Quaternionf().rotationXYZ(0.3f, -0.4f, 0.2f));
        Quaternionf bindRotation = bind.getRotation();
        Vector3f[][] axes = {
                { new Vector3f(1f, 0f, 0f), new Vector3f(0f, 1f, 0f) },
                { new Vector3f(0f, 1f, 0f), new Vector3f(0f, 0f, 1f) },
                { new Vector3f(0f, 0f, 1f), new Vector3f(1f, 0f, 0f) }
        };

        for (Vector3f[] axisPair : axes) {
            HingeJointModel model = HingeJointModel.from(bind,
                    hinge(axisPair[0], axisPair[1], (float) -Math.PI / 2f, (float) Math.PI / 2f));

            assertEquals(0f, rotationDistance(bindRotation, model.localRotation(0f)), EPS,
                    "q=0 must reproduce the bind rotation");

            Quaternionf expectedPositive = new Quaternionf(bindRotation)
                    .mul(new Quaternionf().rotationAxis((float) Math.PI / 2f, axisPair[0]));
            assertEquals(0f, rotationDistance(expectedPositive, model.localRotation((float) Math.PI / 2f)), EPS,
                    "positive quarter turn around " + axisPair[0]);

            Quaternionf expectedNegative = new Quaternionf(bindRotation)
                    .mul(new Quaternionf().rotationAxis((float) -Math.PI / 2f, axisPair[0]));
            assertEquals(0f, rotationDistance(expectedNegative, model.localRotation((float) -Math.PI / 2f)), EPS,
                    "negative quarter turn around " + axisPair[0]);
        }
    }
}
