package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRuntimeTargetTest {

    private static BoundIkRig bind(RuntimeIkFixtures.BentRig bent, IkSolverRegistry registry) {
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.parseBentAsset(), bent.skeleton(),
                bent.bindings(), cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions.defaults(),
                registry);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static BoundIkRig bindExternal(RuntimeIkFixtures.BentRig bent) {
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                bent.skeleton(), bent.bindings());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static void assertNear(Vector3f expected, Vector3f actual, float tolerance) {
        assertEquals(0f, expected.distance(actual), tolerance,
                () -> "expected " + expected + " but was " + actual);
    }

    @Test
    void targetPriorityIsFrameChainThenFrameTargetThenPersistentChainThenPersistentTarget() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setFrameTarget("goalTarget", RuntimeIkFixtures.input(0f, 1f, 2.8f)));
            assertTrue(runtime.setFrameChainTarget("support", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));

            runtime.evaluate(pose);
            assertNear(new Vector3f(-1f, 1f, 1.5f), pose.absolutePosition(bent.tip()), 0.02f);

            runtime.clearFrameTargets();
            runtime.evaluate(pose);
            assertNear(new Vector3f(1f, 1f, 1.5f), pose.absolutePosition(bent.tip()), 0.02f);

            assertTrue(runtime.setChainTarget("support", RuntimeIkFixtures.input(0f, 2f, 1.7f)));
            runtime.evaluate(pose);
            assertNear(new Vector3f(0f, 2f, 1.7f), pose.absolutePosition(bent.tip()), 0.02f);

            assertTrue(runtime.clearChainTarget("support"));
            runtime.evaluate(pose);
            assertNear(new Vector3f(1f, 1f, 1.5f), pose.absolutePosition(bent.tip()), 0.02f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void sharedTargetDoesNotBecomeAccidentalSharedChainOverride() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.twoChainExternalAsset("lattice:caliko"),
                two.skeleton(), two.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(two.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkEvaluationResult first = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED, first.results().get("chainB").status());
            Transform previousB = pose.correctionCopy(two.bArm());

            assertTrue(runtime.setChainTarget("chainA", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            IkEvaluationResult second = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED, second.results().get("chainA").status());
            assertEquals(IkSolveStatus.SATISFIED, second.results().get("chainB").status());
            assertEquals(previousB, pose.correctionCopy(two.bArm()),
                    "chainA override must not change chainB's correction");
            assertNear(new Vector3f(-1f, 1f, 1.5f), pose.absolutePosition(two.aTip()), 0.02f);
            assertNear(new Vector3f(1f, 1f, 1.5f), pose.absolutePosition(two.bTip()), 0.02f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void unknownIdsReturnFalseAndDoNotMutate() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertFalse(runtime.setTarget("missing", RuntimeIkFixtures.input(1f, 0f, 0f)));
            assertFalse(runtime.setFrameTarget("missing", RuntimeIkFixtures.input(1f, 0f, 0f)));
            assertFalse(runtime.setChainTarget("missing", RuntimeIkFixtures.input(1f, 0f, 0f)));
            assertFalse(runtime.setFrameChainTarget("missing", RuntimeIkFixtures.input(1f, 0f, 0f)));
            assertFalse(runtime.setChainEnabled("missing", true));
            assertFalse(runtime.clearTarget("missing"));
            assertFalse(runtime.clearChainTarget("missing"));
            assertTrue(runtime.results().isEmpty());
        } finally {
            runtime.close();
        }
    }

    @Test
    void unsupportedDynamicInputIsRejectedAndPriorTargetRetained() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertFalse(runtime.setTarget("goalTarget", RuntimeIkFixtures.partialInput(0f, 3f, 0f)),
                    "partial position mask is not a caliko capability");
            assertFalse(runtime.setFrameChainTarget("support", RuntimeIkFixtures.partialInput(0f, 3f, 0f)));

            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status());
            assertNear(new Vector3f(1f, 1f, 1.5f), pose.absolutePosition(bent.tip()), 0.02f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void noTargetExternalSourceYieldsNoTaskAndLeavesPoseUntouched() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        Vector3f before = pose.absolutePosition(bent.tip());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.NO_TARGET, result.status());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertEquals(0, pose.correctionWrites());
            assertEquals(before, pose.absolutePosition(bent.tip()));
        } finally {
            runtime.close();
        }
    }

    @Test
    void disablingChainResetsCorrectionsToAuthoredBase() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        Vector3f basePosition = pose.absolutePosition(bent.tip());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertEquals(IkSolveStatus.SATISFIED, runtime.evaluate(pose).results().get("support").status());

            assertTrue(runtime.setChainEnabled("support", false));
            IkSolveResult disabled = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.DISABLED, disabled.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, disabled.poseDisposition());
            assertTrue(disabled.positionResidualBlocks().isEmpty());
            assertTrue(pose.correctionCopy(bent.base()).isIdentity());
            assertTrue(pose.correctionCopy(bent.arm()).isIdentity());
            assertNear(basePosition, pose.absolutePosition(bent.tip()), 1.0e-5f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void twoRuntimesOnSameRigKeepIndependentStateAndCloseIsIsolated() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose firstPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        RuntimeIkFixtures.TestPose secondPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime first = IkRuntime.create(rig, IkSolverRegistry.defaults());
        IkRuntime second = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(first.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(second.setTarget("goalTarget", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            first.evaluate(firstPose);
            second.evaluate(secondPose);

            assertNear(new Vector3f(1f, 1f, 1.5f), firstPose.absolutePosition(bent.tip()), 0.02f);
            assertNear(new Vector3f(-1f, 1f, 1.5f), secondPose.absolutePosition(bent.tip()), 0.02f);

            first.close();
            assertTrue(second.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 2f, 1.7f)));
            assertEquals(IkSolveStatus.SATISFIED, second.evaluate(secondPose).results().get("support").status());
        } finally {
            second.close();
        }
    }

    @Test
    void closeIsIdempotentAndRejectsFurtherMutationAndEvaluation() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        runtime.close();
        runtime.close();
        assertThrows(IllegalStateException.class,
                () -> runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
        assertThrows(IllegalStateException.class, () -> runtime.setChainEnabled("support", false));
        assertThrows(IllegalStateException.class, () -> runtime.clearFrameTargets());
        assertThrows(IllegalStateException.class, () -> runtime.evaluate(pose));
    }

    @Test
    void rotatedTranslatedRootStillSolvesDefinitionBoneTarget() {
        Transform rootTransform = new Transform().translate(3f, -2f, 1f)
                .mul(new org.joml.Quaternionf().rotateY(0.4f));
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig(rootTransform);
        BoundIkRig rig = bind(bent, IkSolverRegistry.defaults());
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status());
            assertTrue(result.positionResidualBlocks().orElseThrow() <= 0.01d);
            assertNear(pose.absolutePosition(bent.goal()), pose.absolutePosition(bent.tip()), 0.02f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void effectiveChainIdsArePrefixedWhileTargetIdsStayOriginal() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                bent.skeleton(), bent.bindings(),
                new cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions("p:"));
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertFalse(runtime.setChainTarget("support", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setChainTarget("p:support", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertTrue(evaluation.results().containsKey("p:support"));
            assertEquals(IkSolveStatus.SATISFIED, evaluation.results().get("p:support").status());
        } finally {
            runtime.close();
        }
    }

    @Test
    void resultsAndDiagnosticsAreImmutableSnapshots() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertThrows(UnsupportedOperationException.class,
                    () -> evaluation.results().put("x", evaluation.results().get("support")));
            IkSolveResult result = evaluation.results().get("support");
            assertThrows(UnsupportedOperationException.class,
                    () -> result.diagnostics().add(result.diagnostics().isEmpty()
                            ? null : result.diagnostics().get(0)));
            assertThrows(UnsupportedOperationException.class, () -> runtime.results().clear());
        } finally {
            runtime.close();
        }
    }
}
