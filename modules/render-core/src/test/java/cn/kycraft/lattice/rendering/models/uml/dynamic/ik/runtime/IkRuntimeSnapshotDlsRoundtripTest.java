package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntimeSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** P3 slice 7: a real six-HINGE DLS pose survives a snapshot into a fresh runtime and Skeleton. */
class IkRuntimeSnapshotDlsRoundtripTest {

    @Test
    void acceptedSixAxisPoseRoundtripsIntoAFreshRuntimeBoundToAnotherSkeleton() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        BoundIkRig sourceBound = bind(sourceRig);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());

        IkRuntimeSnapshot snapshot;
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm", DlsFixtures.fullPose(goal)));
            IkSolveResult sourceResult = sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, sourceResult.status(), () -> sourceResult.toString());
            snapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }

        assertEquals(DlsFixtures.fullPose(goal), snapshot.persistentChainOverrides().get("arm"));
        assertEquals(java.util.Map.of("arm", Boolean.TRUE), snapshot.chainEnabled());
        for (int index = 1; index <= DlsFixtures.SIX_HINGES.size(); index++) {
            assertTrue(snapshot.lastCommittedCorrections().containsKey("j" + index),
                    "committed role j" + index + " must be snapshotted: " + snapshot);
        }

        DlsFixtures.SixRig restoredRig = DlsFixtures.sixRig();
        BoundIkRig restoredBound = bind(restoredRig);
        RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(restoredRig.skeleton());
        IkRuntime restoredRuntime = IkRuntime.create(restoredBound, IkSolverRegistry.defaults());
        try {
            IkEvaluationResult evaluation = restoredRuntime.restore(snapshot, restoredPose);
            IkSolveResult result = evaluation.result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), () -> result.toString());
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().orElseThrow() <= DlsFixtures.POSITION_TOLERANCE,
                    "position residual " + result.positionResidualBlocks());
            assertTrue(result.orientationResidualRadians().orElseThrow() <= DlsFixtures.ORIENTATION_TOLERANCE,
                    "orientation residual " + result.orientationResidualRadians());

            IkPose actual = DlsPoseAssertions.effectorPose(restoredPose, restoredRig.tip(),
                    DlsFixtures.NONZERO_OFFSET);
            double position = DlsPoseAssertions.positionResidual(goal, actual);
            double orientation = DlsPoseAssertions.orientationResidual(goal, actual);
            assertTrue(position <= DlsFixtures.POSITION_TOLERANCE, "independent position " + position);
            assertTrue(orientation <= DlsFixtures.ORIENTATION_TOLERANCE,
                    "independent orientation " + orientation);

            for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
                DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
                Bone bone = restoredRig.links().get(index);
                Quaternionf local = DlsPoseAssertions.localRotation(restoredPose, bone);
                float q = DlsPoseAssertions.angle(local, spec);
                assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                        "joint " + (index + 1) + " q=" + q + " outside its hard limits");
                assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                        "joint " + (index + 1) + " rotates outside its axis");
                DlsPoseAssertions.assertAuthoredTranslationAndScale(
                        DlsPoseAssertions.localTransform(restoredPose, bone), spec.offset());
            }

            assertEquals(snapshot.persistentChainOverrides(),
                    restoredRuntime.snapshot().persistentChainOverrides());
            assertNotEquals(0, restoredRuntime.snapshot().lastCommittedCorrections().size());
        } finally {
            restoredRuntime.close();
        }
    }

    private static BoundIkRig bind(DlsFixtures.SixRig rig) {
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return bound.rig().orElseThrow();
    }
}
