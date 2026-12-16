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
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * The {@code previous} seed must come from the current input pose (the runtime-committed
 * correction state), not from a private failed-attempt cache.
 */
class DlsSeedStateTest {

    @Test
    void firstCallPreviousSeedStartsFromTheNonzeroCurrentPose() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        applyAngles(pose, rig, DlsFixtures.KNOWN_ANGLES);
        IkPose neutral = DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET);
        float[] before = measureAngles(pose, rig);

        SolverSettings settings = previousSeedSettings();
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(neutral)));
            IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(),
                    String.valueOf(result.diagnostics()));
            assertEquals(0, result.iterationsUsed(),
                    "a neutral target at the current pose must need zero DLS steps");
            assertAnglesEqual(before, measureAngles(pose, rig));
            assertPoseEqual(neutral, DlsPoseAssertions.effectorPose(pose, rig.tip(),
                    DlsFixtures.NONZERO_OFFSET));
        }
    }

    @Test
    void failedAttemptDoesNotPoisonTheNextNeutralCurrentPoseTarget() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        SolverSettings settings = previousSeedSettings();
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            IkPose reachable = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(reachable)));
            assertEquals(IkSolveStatus.SATISFIED, runtime.evaluate(pose).result("arm").orElseThrow().status());
            float[] committed = measureAngles(pose, rig);

            IkPose unreachable = new IkPose(new Vector3f(50f, 40f, 30f),
                    new Quaternionf().rotationX(1.2f).mul(reachable.orientation()).normalize());
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(unreachable)));
            IkSolveResult failed = runtime.evaluate(pose).result("arm").orElseThrow();
            assertNotEquals(IkSolveStatus.SATISFIED, failed.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition());

            IkPose neutral = DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET);
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(neutral)));
            IkSolveResult recovered = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, recovered.status(),
                    String.valueOf(recovered.diagnostics()));
            assertEquals(0, recovered.iterationsUsed(),
                    "the seed must be the committed current pose, not the failed candidate");
            assertAnglesEqual(committed, measureAngles(pose, rig));
            assertPoseEqual(neutral, DlsPoseAssertions.effectorPose(pose, rig.tip(),
                    DlsFixtures.NONZERO_OFFSET));
        }
    }

    // ------------------------------------------------------------------

    private static SolverSettings previousSeedSettings() {
        return DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 120, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "previous");
    }

    private static void applyAngles(RuntimeIkFixtures.TestPose pose, DlsFixtures.SixRig rig,
            float[] angles) {
        for (int index = 0; index < angles.length; index++) {
            Bone bone = rig.links().get(index);
            HingeJointModel model = HingeJointModel.from(
                    pose.readBindLocal(bone, new Transform()),
                    DlsFixtures.sixJoints().get(index));
            pose.setCorrectionDirect(bone, model.correction(
                    pose.readBaseLocal(bone, new Transform()), angles[index]));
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
}
