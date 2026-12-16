package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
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
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** P3 slice 7: restored corrections are candidates reprojected against the current authored base. */
class IkRuntimeSnapshotHistoryTest {

    private static final float DEGREES = (float) Math.PI / 180f;

    @Test
    void previousCommittedCorrectionsPreserveTheLastAcceptedPoseForANewUnreachableTarget() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        IkRuntime sourceRuntime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        Transform acceptedTip;
        IkRuntimeSnapshot snapshot;
        try {
            assertTrue(sourceRuntime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("support").orElseThrow().status());
            acceptedTip = sourcePose.absoluteCopy(bent.tip());
            assertTrue(sourceRuntime.setTarget("goalTarget", RuntimeIkFixtures.input(10f, 0f, 0f)));
            snapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }

        assertFalse(snapshot.lastCommittedCorrections().isEmpty());
        assertEquals(RuntimeIkFixtures.input(10f, 0f, 0f), snapshot.persistentTargets().get("goalTarget"));

        RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime restored = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkEvaluationResult evaluation = restored.restore(snapshot, restoredPose);
            IkSolveResult result = evaluation.result("support").orElseThrow();
            assertFalse(result.status() == IkSolveStatus.SATISFIED,
                    "an old accepted pose must not satisfy the new unreachable target");
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, result.poseDisposition());
            assertEquals(0f, acceptedTip.getPosition().distance(restoredPose.absolutePosition(bent.tip())),
                    1.0e-5f, "the restored history must reproduce the last accepted host pose");
            double distance = acceptedTip.getPosition().distance(new Vector3f(10f, 0f, 0f));
            assertEquals(distance, result.positionResidualBlocks().orElseThrow(), 1.0e-3,
                    "the residual must be measured against the new target on the reused pose");
            assertEquals(RuntimeIkFixtures.input(10f, 0f, 0f),
                    restored.snapshot().persistentTargets().get("goalTarget"));
        } finally {
            restored.close();
        }
    }

    @Test
    void changedRootFrameReprojectsHingeHistoryWithoutStaleSatisfiedOrLostAuthoredTransforms() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        BoundIkRig sourceBound = bind(sourceRig);
        IkPose reachable = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        float[] acceptedQ = new float[DlsFixtures.SIX_HINGES.size()];
        IkRuntimeSnapshot snapshot;
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm", DlsFixtures.fullPose(reachable)));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            for (int index = 0; index < acceptedQ.length; index++) {
                acceptedQ[index] = DlsPoseAssertions.angle(
                        DlsPoseAssertions.localRotation(sourcePose, sourceRig.links().get(index)),
                        DlsFixtures.SIX_HINGES.get(index));
            }
            IkPose unreachable = new IkPose(new Vector3f(1000f, -1000f, 1000f),
                    new Quaternionf().rotationXYZ(1f, 2f, 3f));
            assertTrue(sourceRuntime.setChainTarget("arm", DlsFixtures.fullPose(unreachable)));
            snapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }
        IkPose unreachableGoal = snapshot.persistentChainOverrides().get("arm").pose();

        Matrix4f root = new Matrix4f().translation(3f, -2f, 1f).rotateY(40f * DEGREES).scale(1.5f);
        DlsFixtures.SixRig targetRig = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, root);
        BoundIkRig targetBound = bind(targetRig);
        RuntimeIkFixtures.TestPose targetPose = new RuntimeIkFixtures.TestPose(targetRig.skeleton());
        IkRuntime restored = IkRuntime.create(targetBound, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = restored.restore(snapshot, targetPose).result("arm").orElseThrow();
            assertFalse(result.status() == IkSolveStatus.SATISFIED,
                    "a stale accepted pose must not report the new unreachable target as satisfied");
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, result.poseDisposition());

            for (int index = 0; index < acceptedQ.length; index++) {
                DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
                Bone bone = targetRig.links().get(index);
                Quaternionf local = DlsPoseAssertions.localRotation(targetPose, bone);
                float q = DlsPoseAssertions.angle(local, spec);
                assertEquals(acceptedQ[index], q, 1.0e-4f,
                        "joint " + (index + 1) + " must be reprojected onto the current base");
                assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                        "joint " + (index + 1) + " q=" + q + " outside its hard limits");
                assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                        "joint " + (index + 1) + " rotates outside its single axis");
                DlsPoseAssertions.assertAuthoredTranslationAndScale(
                        DlsPoseAssertions.localTransform(targetPose, bone), spec.offset());
            }

            Transform rootAbsolute = targetPose.absoluteCopy(targetRig.rig());
            assertEquals(3f, rootAbsolute.getPosition().x, 1.0e-5f);
            assertEquals(-2f, rootAbsolute.getPosition().y, 1.0e-5f);
            assertEquals(1f, rootAbsolute.getPosition().z, 1.0e-5f);
            Matrix4f matrix = rootAbsolute.transform();
            assertEquals(1.5f, new Vector3f(matrix.m00(), matrix.m10(), matrix.m20()).length(), 1.0e-4f);
            assertEquals(1.5f, new Vector3f(matrix.m01(), matrix.m11(), matrix.m21()).length(), 1.0e-4f);
            assertEquals(1.5f, new Vector3f(matrix.m02(), matrix.m12(), matrix.m22()).length(), 1.0e-4f,
                    "the new authored root scale must stay owned by the base pose");

            IkPose actual = DlsPoseAssertions.effectorPose(targetPose, targetRig.tip(),
                    DlsFixtures.NONZERO_OFFSET);
            double independent = DlsPoseAssertions.positionResidual(unreachableGoal, actual);
            assertTrue(independent > 100d, "the fixture target must be clearly unreachable: " + independent);
            assertEquals(independent, result.positionResidualBlocks().orElseThrow(), 1.0e-3,
                    "the residual must describe the current target and reprojected pose");
            assertEquals(Map.of("arm", Boolean.TRUE), restored.snapshot().chainEnabled());
            assertEquals(snapshot.persistentChainOverrides(), restored.snapshot().persistentChainOverrides());
        } finally {
            restored.close();
        }
    }

    @Test
    void unsupportedCurrentGeometryFailsEvaluationWithoutWritingHostOrLosingIntent() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        BoundIkRig bound = bind(rig);
        IkPose reachable = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntimeSnapshot snapshot;
        IkRuntime sourceRuntime = IkRuntime.create(bound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm", DlsFixtures.fullPose(reachable)));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            snapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }

        RuntimeIkFixtures.TestPose unsupported = new RuntimeIkFixtures.TestPose(rig.skeleton());
        unsupported.setBaseLocal(rig.links().get(2),
                new Transform().translate(0.12f, 0.85f, -0.18f).scale(1f, 2f, 1f));
        IkRuntime restored = IkRuntime.create(bound, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = restored.restore(snapshot, unsupported).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status(), () -> result.toString());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertEquals(0, unsupported.correctionWrites(),
                    "a rejected current geometry must not write any host correction");

            IkRuntimeSnapshot after = restored.snapshot();
            assertEquals(snapshot.persistentChainOverrides(), after.persistentChainOverrides(),
                    "the validated target intent must survive an evaluation failure");
            assertEquals(snapshot.chainEnabled(), after.chainEnabled());
            assertTrue(after.lastCommittedCorrections().isEmpty(),
                    "an unsupported current geometry cannot leave unverified history as committed: " + after);
        } finally {
            restored.close();
        }
    }

    @Test
    void noTargetRestoreKeepsValidatedHistoryWithoutWritingHost() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        BoundIkRig sourceBound = bind(sourceRig);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        IkRuntimeSnapshot sourceSnapshot;
        try {
            assertTrue(sourceRuntime.setChainTarget("arm",
                    DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES))));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            sourceSnapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }
        assertFalse(sourceSnapshot.lastCommittedCorrections().isEmpty());

        IkRuntimeSnapshot noTarget = new IkRuntimeSnapshot(IkRuntimeSnapshot.FORMAT_VERSION,
                Map.of(), Map.of(), sourceSnapshot.chainEnabled(),
                sourceSnapshot.lastCommittedCorrections());
        RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        IkRuntime restored = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = restored.restore(noTarget, restoredPose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.NO_TARGET, result.status(), () -> result.toString());
            assertEquals(0, restoredPose.correctionWrites());
            IkRuntimeSnapshot after = restored.snapshot();
            assertFalse(after.lastCommittedCorrections().isEmpty(),
                    "NO_TARGET must keep validated legal history for later fallback/snapshot: " + after);
            assertEquals(noTarget.lastCommittedCorrections().keySet(),
                    after.lastCommittedCorrections().keySet());
            for (String role : noTarget.lastCommittedCorrections().keySet()) {
                assertEquals(0f, DlsPoseAssertions.rotationDistance(
                                noTarget.lastCommittedCorrections().get(role).orientation(),
                                after.lastCommittedCorrections().get(role).orientation()),
                        1.0e-5f, "role " + role + " must stay at its validated projection");
            }
            assertEquals(noTarget.chainEnabled(), after.chainEnabled());
        } finally {
            restored.close();
        }
    }

    @Test
    void changedJointBaseLocalRefreshesCommittedHistoryToTheActualProjectedCorrections() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        BoundIkRig sourceBound = bind(sourceRig);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        IkRuntimeSnapshot sourceSnapshot;
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm",
                    DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES))));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            assertTrue(sourceRuntime.setChainTarget("arm", DlsFixtures.fullPose(
                    new IkPose(new Vector3f(1000f, -1000f, 1000f),
                            new Quaternionf().rotationXYZ(1f, 2f, 3f)))));
            sourceSnapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }
        IkPose unreachableGoal = sourceSnapshot.persistentChainOverrides().get("arm").pose();

        DlsFixtures.SixRig targetRig = DlsFixtures.sixRig();
        BoundIkRig targetBound = bind(targetRig);
        RuntimeIkFixtures.TestPose targetPose = new RuntimeIkFixtures.TestPose(targetRig.skeleton());
        int changedIndex = 2;
        Bone changedBone = targetRig.links().get(changedIndex);
        Transform changedBase = new Transform().translate(0.05f, 0.9f, -0.2f)
                .mul(new Quaternionf().rotationXYZ(0.2f, -0.15f, 0.1f))
                .scale(1.2f, 1.2f, 1.2f);
        targetPose.setBaseLocal(changedBone, changedBase);

        IkRuntime restored = IkRuntime.create(targetBound, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = restored.restore(sourceSnapshot, targetPose).result("arm").orElseThrow();
            assertFalse(result.status() == IkSolveStatus.SATISFIED,
                    "the unreachable target must not be reported satisfied");
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, result.poseDisposition());

            for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
                DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
                Bone bone = targetRig.links().get(index);
                Quaternionf local = DlsPoseAssertions.localRotation(targetPose, bone);
                float q = DlsPoseAssertions.angle(local, spec);
                assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                        "joint " + (index + 1) + " q=" + q + " outside its hard limits");
                assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                        "joint " + (index + 1) + " rotates outside its single axis");

                Transform composed = DlsPoseAssertions.localTransform(targetPose, bone);
                Transform authored = index == changedIndex ? changedBase
                        : new Transform().translate(spec.offset());
                assertEquals(0f, authored.getPosition().distance(composed.getPosition()), 1.0e-5f,
                        "joint " + (index + 1) + " must preserve its authored translation");
                float scale = index == changedIndex ? 1.2f : 1f;
                Matrix4f matrix = composed.transform();
                assertEquals(scale, new Vector3f(matrix.m00(), matrix.m10(), matrix.m20()).length(), 1.0e-4f);
                assertEquals(scale, new Vector3f(matrix.m01(), matrix.m11(), matrix.m21()).length(), 1.0e-4f);
                assertEquals(scale, new Vector3f(matrix.m02(), matrix.m12(), matrix.m22()).length(), 1.0e-4f);
            }

            IkRuntimeSnapshot after = restored.snapshot();
            for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
                String role = "j" + (index + 1);
                Transform actualCorrection = targetPose.correctionCopy(targetRig.links().get(index));
                IkPose stored = after.lastCommittedCorrections().get(role);
                assertTrue(stored != null, "committed role " + role + " must be snapshot-visible: " + after);
                assertEquals(0f, stored.position().distance(actualCorrection.getPosition()), 1.0e-6f,
                        "role " + role + " position must equal the actual host correction");
                assertEquals(0f, DlsPoseAssertions.rotationDistance(stored.orientation(),
                        actualCorrection.getRotation()), 1.0e-5f,
                        "role " + role + " rotation must equal the actual host correction");
            }
            IkPose sourceChanged = sourceSnapshot.lastCommittedCorrections().get("j" + (changedIndex + 1));
            IkPose actualChanged = after.lastCommittedCorrections().get("j" + (changedIndex + 1));
            assertTrue(DlsPoseAssertions.rotationDistance(sourceChanged.orientation(),
                    actualChanged.orientation()) > 1.0e-3f,
                    "the changed joint base must make the actual correction differ from the source snapshot");

            IkPose actualEffector = DlsPoseAssertions.effectorPose(targetPose, targetRig.tip(),
                    DlsFixtures.NONZERO_OFFSET);
            assertEquals(DlsPoseAssertions.positionResidual(unreachableGoal, actualEffector),
                    result.positionResidualBlocks().orElseThrow(), 1.0e-3);
        } finally {
            restored.close();
        }
    }

    @Test
    void noTargetRestoreKeepsValidatedHistoryForLaterUnreachableFallback() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        BoundIkRig sourceBound = bind(sourceRig);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        float[] acceptedQ = new float[DlsFixtures.SIX_HINGES.size()];
        IkRuntimeSnapshot sourceSnapshot;
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm",
                    DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES))));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            for (int index = 0; index < acceptedQ.length; index++) {
                acceptedQ[index] = DlsPoseAssertions.angle(
                        DlsPoseAssertions.localRotation(sourcePose, sourceRig.links().get(index)),
                        DlsFixtures.SIX_HINGES.get(index));
            }
            assertTrue(sourceRuntime.clearChainTarget("arm"));
            sourceSnapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }
        assertTrue(sourceSnapshot.persistentTargets().isEmpty());
        assertTrue(sourceSnapshot.persistentChainOverrides().isEmpty(),
                "clearing the only runtime override must leave the EXTERNAL target unresolved");
        assertFalse(sourceSnapshot.lastCommittedCorrections().isEmpty());

        DlsFixtures.SixRig targetRig = DlsFixtures.sixRig();
        BoundIkRig targetBound = bind(targetRig);
        RuntimeIkFixtures.TestPose targetPose = new RuntimeIkFixtures.TestPose(targetRig.skeleton());
        IkRuntime restored = IkRuntime.create(targetBound, IkSolverRegistry.defaults());
        try {
            IkSolveResult targetless = restored.restore(sourceSnapshot, targetPose)
                    .result("arm").orElseThrow();
            assertEquals(IkSolveStatus.NO_TARGET, targetless.status(), () -> targetless.toString());
            assertEquals(IkPoseDisposition.UNCHANGED, targetless.poseDisposition());
            assertTrue(targetless.positionResidualBlocks().isEmpty());
            assertTrue(targetless.orientationResidualRadians().isEmpty());
            assertEquals(0, targetPose.correctionWrites(),
                    "a targetless evaluation must not write a fabricated pose to the host");

            IkRuntimeSnapshot afterRestore = restored.snapshot();
            assertFalse(afterRestore.lastCommittedCorrections().isEmpty(),
                    "valid legal history must survive a NO_TARGET restore: " + afterRestore);
            for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
                String role = "j" + (index + 1);
                IkPose source = sourceSnapshot.lastCommittedCorrections().get(role);
                IkPose restoredHistory = afterRestore.lastCommittedCorrections().get(role);
                assertTrue(restoredHistory != null, "role " + role + " must be preserved");
                assertEquals(0f, source.position().distance(restoredHistory.position()), 1.0e-6f);
                assertEquals(0f, DlsPoseAssertions.rotationDistance(source.orientation(),
                        restoredHistory.orientation()), 1.0e-5f,
                        "role " + role + " must stay at its validated projection");
            }

            IkPose unreachable = new IkPose(new Vector3f(1000f, -1000f, 1000f),
                    new Quaternionf().rotationXYZ(1f, 2f, 3f));
            assertTrue(restored.setChainTarget("arm", DlsFixtures.fullPose(unreachable)));
            IkSolveResult reused = restored.evaluate(targetPose).result("arm").orElseThrow();
            assertFalse(reused.status() == IkSolveStatus.SATISFIED);
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, reused.poseDisposition());
            assertTrue(targetPose.correctionWrites() > 0,
                    "the later fallback must submit the preserved history to the host");
            for (int index = 0; index < acceptedQ.length; index++) {
                DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
                Quaternionf local = DlsPoseAssertions.localRotation(targetPose, targetRig.links().get(index));
                float q = DlsPoseAssertions.angle(local, spec);
                assertEquals(acceptedQ[index], q, 1.0e-4f,
                        "joint " + (index + 1) + " must reuse the saved pose");
                assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                        "joint " + (index + 1) + " q=" + q + " outside its hard limits");
                assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                        "joint " + (index + 1) + " rotates outside its single axis");
            }
            IkPose actual = DlsPoseAssertions.effectorPose(targetPose, targetRig.tip(),
                    DlsFixtures.NONZERO_OFFSET);
            assertEquals(DlsPoseAssertions.positionResidual(unreachable, actual),
                    reused.positionResidualBlocks().orElseThrow(), 1.0e-3,
                    "the residual must be measured on the reused pose against the later target");
        } finally {
            restored.close();
        }
    }

    @Test
    void noTargetRestoreWithUnsupportedGeometryDiscardsHistoryAndWritesNothing() {
        DlsFixtures.SixRig sourceRig = DlsFixtures.sixRig();
        BoundIkRig sourceBound = bind(sourceRig);
        RuntimeIkFixtures.TestPose sourcePose = new RuntimeIkFixtures.TestPose(sourceRig.skeleton());
        IkRuntimeSnapshot sourceSnapshot;
        IkRuntime sourceRuntime = IkRuntime.create(sourceBound, IkSolverRegistry.defaults());
        try {
            assertTrue(sourceRuntime.setChainTarget("arm",
                    DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES))));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(sourcePose).result("arm").orElseThrow().status());
            assertTrue(sourceRuntime.clearChainTarget("arm"));
            sourceSnapshot = sourceRuntime.snapshot();
        } finally {
            sourceRuntime.close();
        }
        assertFalse(sourceSnapshot.lastCommittedCorrections().isEmpty());

        DlsFixtures.SixRig unsupportedRig = DlsFixtures.sixRig();
        BoundIkRig unsupportedBound = bind(unsupportedRig);
        RuntimeIkFixtures.TestPose unsupportedPose =
                new RuntimeIkFixtures.TestPose(unsupportedRig.skeleton());
        unsupportedPose.setBaseLocal(unsupportedRig.links().get(2),
                new Transform().translate(0.12f, 0.85f, -0.18f).scale(1f, 2f, 1f));
        IkRuntime restored = IkRuntime.create(unsupportedBound, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = restored.restore(sourceSnapshot, unsupportedPose)
                    .result("arm").orElseThrow();
            // The HINGE geometry gate runs before target resolution, so an unsupported current
            // frame is INVALID_INPUT rather than NO_TARGET; neither may export history or write.
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status(), () -> result.toString());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertEquals(0, unsupportedPose.correctionWrites());
            IkRuntimeSnapshot after = restored.snapshot();
            assertTrue(after.lastCommittedCorrections().isEmpty(),
                    "unprojectable history must be discarded: " + after);
            assertTrue(after.persistentTargets().isEmpty());
            assertTrue(after.persistentChainOverrides().isEmpty());
        } finally {
            restored.close();
        }
    }

    private static BoundIkRig bind(DlsFixtures.SixRig rig) {
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return bound.rig().orElseThrow();
    }
}
