package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

/**
 * Public runtime regression: the committed/residual measurement must see a real orientation error
 * even when the relative quaternion scalar part rounds to 1.0f (roughly 2e-4 rad here).
 */
class DlsRuntimeOrientationResidualTest {

    @Test
    void smallOrientationErrorIsMeasuredAndCannotBeFalselySatisfied() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkPose current = DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET);
        float injected = 2.0e-4f;
        IkPose goal = new IkPose(current.position(),
                new Quaternionf().rotationZ(injected).mul(current.orientation()).normalize());

        SolverSettings settings = DlsFixtures.dlsSettings(1.0e-6f, 1.0e-6f, 0f, 4096, 20, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));

        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", DlsFixtures.fullPose(goal)));
            IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();

            assertNotEquals(IkSolveStatus.SATISFIED, result.status(),
                    "maxRotationStep=0 cannot rotate, so a 2e-4 rad error must not be SATISFIED");
            assertTrue(result.orientationResidualRadians().isPresent(),
                    String.valueOf(result.diagnostics()));
            double residual = result.orientationResidualRadians().orElseThrow();
            assertTrue(residual > 1.0e-6,
                    "runtime must report the real small-angle residual, was " + residual);
            assertEquals(injected, residual, 5.0e-5, "residual should measure the injected error");
        }
    }

    @Test
    void partialOrientationMaskMeasuresOnlyActiveComponents() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose goal = injectedGoal(rig, 2.0e-4f);
        SolverSettings settings = DlsFixtures.dlsSettings(1.0e-6f, 1.0e-6f, 0f, 4096, 20, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");

        IkTargetInput maskedOut = new IkTargetInput(goal,
                new IkTaskMask(false, false, false, true, true, false), new IkTaskWeights(0f, 1f));
        IkSolveResult ignored = solve(rig, settings, maskedOut);
        assertEquals(IkSolveStatus.SATISFIED, ignored.status(),
                "an error only on a masked-out axis must not block satisfaction");
        assertEquals(0d, ignored.orientationResidualRadians().orElseThrow(), 1.0e-9);

        IkTargetInput maskedIn = new IkTargetInput(goal,
                new IkTaskMask(false, false, false, false, false, true), new IkTaskWeights(0f, 1f));
        IkSolveResult measured = solve(rig, settings, maskedIn);
        assertNotEquals(IkSolveStatus.SATISFIED, measured.status());
        assertEquals(2.0e-4f, measured.orientationResidualRadians().orElseThrow(), 5.0e-5);
    }

    private static IkPose injectedGoal(DlsFixtures.SixRig rig, float error) {
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkPose current = DlsPoseAssertions.effectorPose(pose, rig.tip(), DlsFixtures.NONZERO_OFFSET);
        return new IkPose(current.position(),
                new Quaternionf().rotationZ(error).mul(current.orientation()).normalize());
    }

    private static IkSolveResult solve(DlsFixtures.SixRig rig, SolverSettings settings, IkTargetInput input) {
        IkBindResult bound = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", input));
            return runtime.evaluate(pose).result("arm").orElseThrow();
        }
    }
}
