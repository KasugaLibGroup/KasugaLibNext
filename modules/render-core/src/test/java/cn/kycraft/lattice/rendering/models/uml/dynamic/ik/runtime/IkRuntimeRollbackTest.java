package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

class IkRuntimeRollbackTest {

    private static BoundIkRig bindOneLink(ScriptedSolvers.Provider provider,
            RuntimeIkFixtures.OneLinkRig one) {
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.oneLinkAsset(provider.id()),
                one.skeleton(), one.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static boolean hasCode(IkSolveResult result, IkDiagnostic.Code code) {
        return result.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code() == code);
    }

    @Test
    void backendExceptionDiscardsCandidateAndRestoresLastCommittedCorrection() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Mode[] mode = { ScriptedSolvers.Mode.WRITE_VALID };
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> mode[0]);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult satisfied = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, satisfied.status());
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, satisfied.poseDisposition());

            mode[0] = ScriptedSolvers.Mode.THROW;
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 2f)));
            IkSolveResult failed = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, failed.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition());
            assertTrue(hasCode(failed, IkDiagnostic.Code.BACKEND_FAILURE));
            assertEquals((float) Math.PI / 2f,
                    pose.correctionCopy(one.base()).getRotation()
                            .getEulerAnglesXYZ(new org.joml.Vector3f()).y, 1.0e-4f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonFiniteCandidateIsRejectedAndBaseProjectionIsUsed() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.NONFINITE);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());
            assertTrue(hasCode(result, IkDiagnostic.Code.INVALID_CORRECTION));
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void writeOutsideOwnedChainIsRejected() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.FOREIGN);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.FOREIGN_CORRECTION_BONE));
            assertTrue(pose.correctionCopy(one.tip()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void constructorFailureClosesEarlierSolvers() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        ScriptedSolvers.FailingCreateProvider provider = new ScriptedSolvers.FailingCreateProvider();
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.twoChainExternalAsset(provider.id()),
                two.skeleton(), two.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));

        assertThrows(IllegalStateException.class, () -> IkRuntime.create(bound.rig().orElseThrow(), registry));
        assertEquals(1, provider.created.size());
        assertTrue(provider.created.get(0).closed, "the earlier solver must be closed on construction failure");
    }

    @Test
    void budgetIsReservedBeforeEachPassAndNeverExceeded() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        SolverSettings tiny = new SolverSettings("lattice:caliko", 0.000625f,
                (float) Math.toRadians(0.1), (float) Math.toRadians(45), 5, 8, 16,
                0, 0f, 0f, 0f, new float[0], "");
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset(tiny), bent.skeleton(),
                bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BUDGET_EXHAUSTED, result.status());
            assertEquals(0, result.workUnitsReserved());
            assertEquals(0, result.iterationsUsed());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());
        } finally {
            runtime.close();
        }

        SolverSettings onePass = new SolverSettings("lattice:caliko", 0.000625f,
                (float) Math.toRadians(0.1), (float) Math.toRadians(45), 20, 8, 16,
                0, 0f, 0f, 0f, new float[0], "");
        IkBindResult onePassBound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset(onePass),
                bent.skeleton(), bent.bindings());
        assertTrue(onePassBound.isSuccess(), () -> String.valueOf(onePassBound.diagnostics()));
        RuntimeIkFixtures.TestPose secondPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime second = IkRuntime.create(onePassBound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            assertTrue(second.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult result = second.evaluate(secondPose).results().get("support");
            assertTrue(result.workUnitsReserved() <= 20, "budget must never be exceeded");
            assertTrue(result.iterationsUsed() <= 1, "only one pass fits the 20-unit budget");
            assertNotEquals(IkSolveStatus.INVALID_INPUT, result.status());
        } finally {
            second.close();
        }
    }
}
