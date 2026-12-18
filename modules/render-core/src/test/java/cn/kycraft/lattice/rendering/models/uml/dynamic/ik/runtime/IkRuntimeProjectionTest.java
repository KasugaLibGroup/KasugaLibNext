package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

class IkRuntimeProjectionTest {

    @Test
    void projectedBaseClampsIdentityIntoAsymmetricLegacyEulerLimits() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.legacyExternalAsset(
                        RuntimeIkFixtures.legacyEuler("arm",
                                new float[] { 0.2f, -3f, -3f },
                                new float[] { 1f, 3f, 3f })),
                bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            // Provably unreachable: total link length is 3, target is 10 blocks away.
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(10f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertFalse(result.status() == IkSolveStatus.SATISFIED);
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());

            float eulerX = pose.correctionCopy(bent.arm()).getRotation()
                    .getEulerAnglesXYZ(new org.joml.Vector3f()).x;
            assertTrue(eulerX >= 0.2f - 1.0e-3f && eulerX <= 1f + 1.0e-3f,
                    "the projected base must respect the declared asymmetric legacy Euler box: " + eulerX);

            float actual = pose.absolutePosition(bent.tip())
                    .distance(new org.joml.Vector3f(10f, 0f, 0f));
            assertTrue(result.positionResidualBlocks().isPresent());
            assertEquals(actual, result.positionResidualBlocks().getAsDouble(), 1.0e-3);
        } finally {
            runtime.close();
        }
    }
}
