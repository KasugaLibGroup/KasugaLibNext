package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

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
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRuntimeInputValidationTest {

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

    private static Transform nonFiniteTransform() {
        Matrix4f matrix = new Matrix4f();
        matrix.m00(Float.NaN);
        return new Transform(matrix, new Matrix3f());
    }

    @Test
    void nullAttemptIsRejectedAsBackendErrorWithoutOutputMutation() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.NULL_ATTEMPT);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.BACKEND_FAILURE));
            assertEquals(0, pose.correctionWrites());
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void attemptClaimingMoreWorkThanBudgetIsRejectedAsBackendError() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.OVER_BUDGET);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.BACKEND_FAILURE));
            assertEquals(0, pose.correctionWrites());
        } finally {
            runtime.close();
        }
    }

    @Test
    void projectiveCorrectionIsRejectedAsInvalidCorrection() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.PROJECTIVE);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.INVALID_CORRECTION));
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonFiniteNormalCorrectionIsRejected() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.BAD_NORMAL);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.INVALID_CORRECTION));
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonFiniteInputPoseIsClassifiedWithoutOutputMutation() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.WRITE_VALID);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        pose.setBaseLocal(one.base(), nonFiniteTransform());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertEquals(0, pose.correctionWrites());
            assertTrue(hasCode(result, IkDiagnostic.Code.INVALID_VALUE));
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonFiniteDefinitionTargetIsClassifiedWithoutOutputMutation() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.parseBentAsset(), bent.skeleton(),
                bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        pose.setBaseLocal(bent.goal(), nonFiniteTransform());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertEquals(0, pose.correctionWrites());
        } finally {
            runtime.close();
        }
    }

    @Test
    void unownedAncestorWriteIsDiscardedBeforeFallbackResidual() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.FOREIGN_ANCESTOR);
        BoundIkRig rig = bindOneLink(provider, one);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertTrue(hasCode(result, IkDiagnostic.Code.FOREIGN_CORRECTION_BONE));
            assertTrue(pose.correctionCopy(one.rig()).isIdentity(),
                    "the unowned ancestor correction must stay unchanged on the host");

            float actual = pose.absolutePosition(one.tip())
                    .distance(new org.joml.Vector3f(2f, 0f, 0f));
            assertTrue(result.positionResidualBlocks().isPresent());
            assertEquals(actual, result.positionResidualBlocks().getAsDouble(), 1.0e-3,
                    "fallback residual must be measured after discarding the unowned ancestor write");
        } finally {
            runtime.close();
        }
    }

    @Test
    void hugeFabrikIterationConfigurationExhaustsBudgetWithoutOverflow() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        SolverSettings huge = new SolverSettings("lattice:caliko", 0.000625f,
                (float) Math.toRadians(0.1), (float) Math.toRadians(45), 5, 1, Integer.MAX_VALUE,
                0, 0f, 0f, 0f, new float[0], "");
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset(huge), bent.skeleton(),
                bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BUDGET_EXHAUSTED, result.status());
            assertEquals(0, result.iterationsUsed());
            assertEquals(0, result.workUnitsReserved());
            assertFalse(result.workUnitsReserved() < 0);
        } finally {
            runtime.close();
        }
    }
}
