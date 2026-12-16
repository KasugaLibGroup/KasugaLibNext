package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * P3 acceptance: the six-hinge arm is solved by the real coupled DLS provider, and the committed
 * pose is independently re-measured from the host pose.
 */
class DlsSixHingeAcceptanceTest {

    /**
     * Uses tolerance values that the DLS arms can actually reach within the budget; the assertion
     * still demands both six-axis residuals under their own tolerance.
     */
    @Test
    void sixHingeReachablePoseIsSatisfiedWithAllSixHardLimits() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), "six-hinge DLS chain must bind: " + bound.diagnostics());
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(goal)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            IkSolveResult result = evaluation.result("arm").orElseThrow();

            assertEquals(IkSolveStatus.SATISFIED, result.status(),
                    "real coupled DLS must reach the six-axis pose: " + result.diagnostics());
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().orElse(1d) <= DlsFixtures.POSITION_TOLERANCE,
                    "position residual " + result.positionResidualBlocks());
            assertTrue(result.orientationResidualRadians().orElse(1d) <= DlsFixtures.ORIENTATION_TOLERANCE,
                    "orientation residual " + result.orientationResidualRadians());
            assertTrue(result.iterationsUsed() > 0, "DLS must report its real outer steps");
            assertTrue(result.workUnitsReserved() >= result.iterationsUsed(),
                    "work units are reserved per DLS step and line-search probe");
            assertTrue(pose.correctionWrites() > 0, "the committed host pose must change");
            assertSixHinges(pose, rig);
            IkPose actual = DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET);
            double position = DlsPoseAssertions.positionResidual(goal, actual);
            double orientation = DlsPoseAssertions.orientationResidual(goal, actual);
            assertTrue(position <= DlsFixtures.POSITION_TOLERANCE, "independent position measurement " + position);
            assertTrue(orientation <= DlsFixtures.ORIENTATION_TOLERANCE, "independent orientation measurement " + orientation);
            assertEquals(position, result.positionResidualBlocks().orElseThrow(), 1.0e-7,
                    "runtime residual must match the independent position measurement");
            assertEquals(orientation, result.orientationResidualRadians().orElseThrow(), 2.0e-6,
                    "runtime orientation residual must measure the real small angle, not 0");
            assertNotEquals(0f, DlsPoseAssertions.angle(
                    DlsPoseAssertions.localRotation(pose, rig.links().get(0)),
                    DlsFixtures.SIX_HINGES.get(0)));
        }
    }

    private static void assertSixHinges(RuntimeIkFixtures.TestPose pose, DlsFixtures.SixRig rig) {
        for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
            DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
            Bone bone = rig.links().get(index);
            var local = DlsPoseAssertions.localRotation(pose, bone);
            float q = DlsPoseAssertions.angle(local, spec);
            assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                    "joint " + (index + 1) + " q=" + q + " outside [" + spec.min() + "," + spec.max() + "]");
            assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                    "joint " + (index + 1) + " rotates outside its axis");
            assertEquals(0f, DlsPoseAssertions.rotationDistance(local,
                    new org.joml.Quaternionf().rotationAxis(q, spec.axis())), 1.0e-4f,
                    "joint " + (index + 1) + " is not a pure single-axis rotation");
            DlsPoseAssertions.assertAuthoredTranslationAndScale(
                    DlsPoseAssertions.localTransform(pose, bone), spec.offset());
        }
    }
}
