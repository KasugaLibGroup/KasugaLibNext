package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

class IkRuntimeSolveTest {

    @Test
    void alreadySatisfiedChainReturnsWithoutWritingCorrections() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult bound = IkRigBinder.bind(
                RuntimeIkFixtures.externalAsset("lattice:caliko"), bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            // The authored tip already sits at (0,1,2); this is the neutral early-return case.
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 1f, 2f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status());
            assertEquals(0, result.iterationsUsed());
            assertEquals(0, result.workUnitsReserved());
            assertTrue(pose.correctionCopy(bent.base()).isIdentity());
            assertTrue(pose.correctionCopy(bent.arm()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void integratedDefinitionSolvesReachablePosition() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkAssetDefinition definition = RuntimeIkFixtures.parseBentAsset();
        IkBindResult bound = IkRigBinder.bind(definition, bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();

        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        Vector3f before = pose.absolutePosition(bent.tip());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            var evaluation = runtime.evaluate(pose);
            IkSolveResult result = evaluation.results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status());
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().isPresent());
            double reported = result.positionResidualBlocks().getAsDouble();
            assertTrue(Double.isFinite(reported) && reported >= 0d, "reported residual must be finite/non-negative");
            assertTrue(reported <= 0.01f, "SATISFIED requires the active tolerance check: " + reported);

            Vector3f after = pose.absolutePosition(bent.tip());
            assertNotEquals(before, after, "the host pose must actually move");
            assertTrue(pose.correctionCopy(bent.arm()).transform().isFinite(),
                    "the arm must carry a finite correction");
            float residual = after.distance(pose.absolutePosition(bent.goal()));
            assertTrue(residual <= 0.01f, "actual effector residual must reach the target tolerance: " + residual);
        } finally {
            runtime.close();
        }
    }
}
