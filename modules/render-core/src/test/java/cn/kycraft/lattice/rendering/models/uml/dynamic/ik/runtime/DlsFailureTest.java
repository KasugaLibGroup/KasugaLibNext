package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

/** KEEP_LAST_VALID: a failed DLS candidate must never replace the last accepted pose. */
class DlsFailureTest {

    @Test
    void unreachableGoalReusesTheLastAcceptedPoseAndKeepsItAcrossRepeats() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose reachable = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(reachable)));
            IkSolveResult accepted = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, accepted.status());
            float[] acceptedAngles = measureAngles(pose, rig);
            IkPose acceptedPose = DlsPoseAssertions.effectorPose(pose, rig.tip(),
                    DlsFixtures.NONZERO_OFFSET);

            IkPose unreachable = new IkPose(new Vector3f(50f, 40f, 30f),
                    new Quaternionf().rotationX(1.2f).mul(reachable.orientation()).normalize());
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(unreachable)));
            IkSolveResult failed = runtime.evaluate(pose).result("arm").orElseThrow();

            assertNotEquals(IkSolveStatus.SATISFIED, failed.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition(),
                    String.valueOf(failed.diagnostics()));
            assertTrue(failed.positionResidualBlocks().isPresent()
                    && Double.isFinite(failed.positionResidualBlocks().getAsDouble()));
            assertTrue(failed.orientationResidualRadians().isPresent()
                    && Double.isFinite(failed.orientationResidualRadians().getAsDouble()));
            assertAnglesEqual(acceptedAngles, measureAngles(pose, rig));
            assertPoseEqual(acceptedPose, DlsPoseAssertions.effectorPose(pose, rig.tip(),
                    DlsFixtures.NONZERO_OFFSET));
            assertWithinLimits(measureAngles(pose, rig));

            IkSolveResult repeated = runtime.evaluate(pose).result("arm").orElseThrow();
            assertNotEquals(IkSolveStatus.SATISFIED, repeated.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, repeated.poseDisposition());
            assertAnglesEqual(acceptedAngles, measureAngles(pose, rig));
            assertPoseEqual(acceptedPose, DlsPoseAssertions.effectorPose(pose, rig.tip(),
                    DlsFixtures.NONZERO_OFFSET));
        }
    }

    @Test
    void failureWithoutHistoryReportsTheProjectedBaseAndFiniteResidual() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            IkPose unreachable = new IkPose(new Vector3f(20f, -30f, 15f),
                    new Quaternionf().rotationXYZ(1f, -1f, 0.5f));
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(unreachable)));
            IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertNotEquals(IkSolveStatus.SATISFIED, result.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition(),
                    String.valueOf(result.diagnostics()));
            assertTrue(result.positionResidualBlocks().isPresent());
            assertTrue(result.orientationResidualRadians().isPresent());
            assertWithinLimits(measureAngles(pose, rig));
            assertTrue(DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET)
                    .position().isFinite());
        }
    }

    private static float[] measureAngles(RuntimeIkFixtures.TestPose pose, DlsFixtures.SixRig rig) {
        float[] angles = new float[rig.links().size()];
        for (int index = 0; index < angles.length; index++) {
            angles[index] = DlsPoseAssertions.angle(
                    DlsPoseAssertions.localRotation(pose, rig.links().get(index)),
                    DlsFixtures.SIX_HINGES.get(index));
        }
        return angles;
    }

    private static void assertAnglesEqual(float[] expected, float[] actual) {
        for (int index = 0; index < expected.length; index++) {
            assertEquals(expected[index], actual[index], 1.0e-5f, "joint " + (index + 1));
        }
    }

    private static void assertPoseEqual(IkPose expected, IkPose actual) {
        assertEquals(0d, DlsPoseAssertions.positionResidual(expected, actual), 1.0e-5);
        assertEquals(0d, DlsPoseAssertions.orientationResidual(expected, actual), 1.0e-5);
    }

    private static void assertWithinLimits(float[] angles) {
        for (int index = 0; index < angles.length; index++) {
            DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
            assertTrue(angles[index] >= spec.min() - 1.0e-4f && angles[index] <= spec.max() + 1.0e-4f,
                    "joint " + (index + 1) + " q=" + angles[index]);
        }
    }
}
