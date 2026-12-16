package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.DlsChainKinematics;

/**
 * Compares the public {@link DlsChainKinematics} Jacobian to a central finite-difference of the
 * literal fixture FK. Row ordering, solve-space axes and the nonzero effector offset are all
 * exercised; no production FK is used to build the oracle.
 */
class DlsJacobianOracleTest {

    private static final float STEP = 1.0e-3f;
    private static final float TOLERANCE = 5.0e-3f;

    @Test
    void positionAndOrientationJacobiansMatchFiniteDifferences() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        DlsChainKinematics kinematics = DlsChainKinematics.capture(
                bound.rig().orElseThrow().chains().get(0), pose);
        assertEquals(6, kinematics.hingeCount());

        float[][] samples = {
                { 0f, 0f, 0f, 0f, 0f, 0f },
                DlsFixtures.KNOWN_ANGLES,
                { 0.2f, 0.2f, -0.4f, 1.1f, -1.2f, 0.5f }
        };
        for (float[] q : samples) {
            float[] position = kinematics.positionJacobian(q);
            float[] orientation = kinematics.orientationJacobian(q);
            float[] expectedOrientation = new float[3 * q.length];
            for (int index = 0; index < q.length; index++) {
                float[] plus = q.clone();
                float[] minus = q.clone();
                plus[index] += STEP;
                minus[index] -= STEP;
                Matrix4f plusMatrix = DlsFixtures.effectorMatrix(plus, DlsFixtures.NONZERO_OFFSET);
                Matrix4f minusMatrix = DlsFixtures.effectorMatrix(minus, DlsFixtures.NONZERO_OFFSET);
                Vector3f plusPosition = plusMatrix.getTranslation(new Vector3f());
                Vector3f minusPosition = minusMatrix.getTranslation(new Vector3f());
                Vector3f derivative = new Vector3f(plusPosition).sub(minusPosition).div(2f * STEP);
                for (int axis = 0; axis < 3; axis++) {
                    assertEquals(derivative.get(axis), position[axis * q.length + index], TOLERANCE,
                            "position row " + axis + " column " + index + " at " + java.util.Arrays.toString(q));
                }
                Quaternionf plusRotation = plusMatrix.getUnnormalizedRotation(new Quaternionf()).normalize();
                Quaternionf minusRotation = minusMatrix.getUnnormalizedRotation(new Quaternionf()).normalize();
                Vector3f angular = angularDerivative(plusRotation, minusRotation);
                expectedOrientation[index] = angular.x;
                expectedOrientation[q.length + index] = angular.y;
                expectedOrientation[2 * q.length + index] = angular.z;
                assertEquals(angular.x, orientation[index], TOLERANCE, "orientation x column " + index);
                assertEquals(angular.y, orientation[q.length + index], TOLERANCE, "orientation y column " + index);
                assertEquals(angular.z, orientation[2 * q.length + index], TOLERANCE, "orientation z column " + index);
            }
        }
    }

    @Test
    void jacobianIncludesTheNonzeroEffectorOffset() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkBindResult withOffset = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(),
                rig.bindings());
        IkBindResult identity = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(),
                DlsFixtures.defaultDls(), DlsFixtures.IDENTITY_OFFSET), rig.skeleton(),
                rig.bindings());
        DlsChainKinematics offsetKinematics = DlsChainKinematics.capture(
                withOffset.rig().orElseThrow().chains().get(0), pose);
        DlsChainKinematics identityKinematics = DlsChainKinematics.capture(
                identity.rig().orElseThrow().chains().get(0), pose);
        float[] q = DlsFixtures.KNOWN_ANGLES.clone();
        float[] offsetJacobian = offsetKinematics.positionJacobian(q);
        float[] identityJacobian = identityKinematics.positionJacobian(q);
        boolean differs = false;
        for (int index = 0; index < offsetJacobian.length; index++) {
            if (Math.abs(offsetJacobian[index] - identityJacobian[index]) > 1.0e-3f) {
                differs = true;
                break;
            }
        }
        assertTrue(differs, "the nonzero effector offset must change the position Jacobian rows");
        assertTrue(identityKinematics.effectorPosition(q, new Vector3f()).isFinite());
    }

    /** Rotation vector of {@code plus * inverse(minus)} divided by the central-difference width. */
    private static Vector3f angularDerivative(Quaternionf plus, Quaternionf minus) {
        Quaternionf relative = new Quaternionf(plus).mul(new Quaternionf(minus).conjugate()).normalize();
        if (relative.w < 0f) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        double length = Math.sqrt((double) relative.x * relative.x
                + (double) relative.y * relative.y + (double) relative.z * relative.z);
        if (length < 1.0e-12d) {
            return new Vector3f();
        }
        double angle = 2d * Math.atan2(length, Math.abs((double) relative.w));
        return new Vector3f(relative.x, relative.y, relative.z)
                .mul((float) (angle / length / (2f * STEP)));
    }
}
