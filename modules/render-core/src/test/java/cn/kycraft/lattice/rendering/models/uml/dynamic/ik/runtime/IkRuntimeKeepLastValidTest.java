package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRuntimeKeepLastValidTest {

    @Test
    void unreachableTargetReusesLastLegalPoseAndRecomputesResidual() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.parseBentAsset(),
                bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkSolveResult first = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, first.status());
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, first.poseDisposition());

            Transform baseCorrection = pose.correctionCopy(bent.base());
            Transform armCorrection = pose.correctionCopy(bent.arm());
            Transform baseAbsolute = pose.absoluteCopy(bent.base());
            Transform armAbsolute = pose.absoluteCopy(bent.arm());
            Transform tipAbsolute = pose.absoluteCopy(bent.tip());
            float previousTipDistance = tipAbsolute.getPosition().distance(new Vector3f(10f, 0f, 0f));

            // Provably beyond total chain length (2 + 1 = 3 blocks).
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(10f, 0f, 0f)));
            IkSolveResult failed = runtime.evaluate(pose).results().get("support");
            assertFalse(failed.status() == IkSolveStatus.SATISFIED);
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition());
            assertEquals(baseCorrection, pose.correctionCopy(bent.base()));
            assertEquals(armCorrection, pose.correctionCopy(bent.arm()));
            assertEquals(baseAbsolute, pose.absoluteCopy(bent.base()));
            assertEquals(armAbsolute, pose.absoluteCopy(bent.arm()));
            assertEquals(tipAbsolute, pose.absoluteCopy(bent.tip()));
            assertTrue(failed.positionResidualBlocks().isPresent());
            assertEquals(previousTipDistance, failed.positionResidualBlocks().getAsDouble(), 1.0e-3,
                    "the residual must be measured against the new target on the reused pose");

            IkSolveResult repeated = runtime.evaluate(pose).results().get("support");
            assertFalse(repeated.status() == IkSolveStatus.SATISFIED);
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, repeated.poseDisposition());
            assertEquals(baseCorrection, pose.correctionCopy(bent.base()));
            assertEquals(armCorrection, pose.correctionCopy(bent.arm()));
            assertEquals(tipAbsolute, pose.absoluteCopy(bent.tip()));
        } finally {
            runtime.close();
        }
    }
}
