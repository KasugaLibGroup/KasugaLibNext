package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** Partial masks, orientation-only, q/-q, near pi, singular links, pinned variables and step limits. */
class DlsTaskVariantTest {

    @Test
    void partialPositionAndOrientationMaskSolvesOnlyActiveRows() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkTargetInput input = new IkTargetInput(goal,
                new IkTaskMask(true, false, false, false, true, false), new IkTaskWeights(1f, 1f));
        Outcome outcome = solve(DlsFixtures.defaultAsset(), rig, input, DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        Vector3f positionError = goal.position().sub(outcome.actual().position());
        double maskedPosition = Math.abs(positionError.x);
        double maskedOrientation = Math.abs(DlsPoseAssertions.rotationVector(goal, outcome.actual()).y);
        assertTrue(maskedPosition <= DlsFixtures.POSITION_TOLERANCE, "px " + maskedPosition);
        assertTrue(maskedOrientation <= DlsFixtures.ORIENTATION_TOLERANCE, "ry " + maskedOrientation);
        assertHingesLegal(outcome.pose(), rig);
    }

    @Test
    void orientationOnlyRequestIgnoresPositionError() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Outcome outcome = solve(DlsFixtures.defaultAsset(), rig, DlsFixtures.orientationOnly(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertTrue(outcome.result().positionResidualBlocks().isEmpty(),
                "an orientation-only task must not report a position residual");
        assertTrue(outcome.result().orientationResidualRadians().orElse(1d)
                <= DlsFixtures.ORIENTATION_TOLERANCE);
        assertTrue(DlsPoseAssertions.orientationResidual(goal, outcome.actual())
                <= DlsFixtures.ORIENTATION_TOLERANCE);
        assertHingesLegal(outcome.pose(), rig);
    }

    @Test
    void negatedGoalQuaternionIsTheSamePose() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose pose = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Quaternionf original = pose.orientation();
        Quaternionf negated = new Quaternionf(-original.x, -original.y, -original.z, -original.w);
        IkPose goal = new IkPose(pose.position(), negated);
        Outcome outcome = solve(DlsFixtures.defaultAsset(), rig, DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertTrue(DlsPoseAssertions.orientationResidual(goal, outcome.actual())
                <= DlsFixtures.ORIENTATION_TOLERANCE);
        assertHingesLegal(outcome.pose(), rig);
    }

    @Test
    void nearHalfTurnOrientationErrorStaysFinite() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        RuntimeIkFixtures.TestPose start = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkPose current = DlsPoseAssertions.effectorPose(start, rig.tip(), DlsFixtures.NONZERO_OFFSET);
        Quaternionf halfTurn = new Quaternionf().rotationAxis((float) Math.PI - 0.01f,
                new Vector3f(1f, 1f, 0f).normalize());
        IkPose goal = new IkPose(current.position(),
                halfTurn.mul(current.orientation()).normalize());
        Outcome outcome = solve(DlsFixtures.defaultAsset(), rig, DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertNotEquals(IkSolveStatus.BACKEND_ERROR, outcome.result().status());
        if (outcome.result().positionResidualBlocks().isPresent()) {
            assertTrue(Double.isFinite(outcome.result().positionResidualBlocks().getAsDouble()));
        }
        if (outcome.result().orientationResidualRadians().isPresent()) {
            assertTrue(Double.isFinite(outcome.result().orientationResidualRadians().getAsDouble()));
        }
        assertTrue(outcome.actual().position().isFinite());
        assertTrue(outcome.actual().orientation().isFinite());
        assertHingesLegal(outcome.pose(), rig);
    }

    @Test
    void coaxialTwoHingeChainFailsFinitelyWithoutUnlockingAxes() {
        List<DlsFixtures.HingeSpec> specs = List.of(
                new DlsFixtures.HingeSpec(new Vector3f(0f, 0f, 0f), new Vector3f(0f, 0f, 1f),
                        new Vector3f(1f, 0f, 0f), -1.5f, 1.5f),
                new DlsFixtures.HingeSpec(new Vector3f(0.5f, 0f, 0f), new Vector3f(0f, 0f, 1f),
                        new Vector3f(1f, 0f, 0f), -1.5f, 1.5f));
        DlsFixtures.SixRig rig = DlsFixtures.sixRig(specs, new Matrix4f());
        List<JointDefinition> joints = DlsFixtures.joints(specs);
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 60, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(2), "current");
        IkPose goal = new IkPose(new Vector3f(2f, 2f, 2f),
                new Quaternionf().rotationX(1f).mul(DlsFixtures.NONZERO_OFFSET.orientation()));
        Outcome outcome = solve(DlsFixtures.asset(joints, settings, DlsFixtures.NONZERO_OFFSET),
                rig, DlsFixtures.fullPose(goal), DlsFixtures.NONZERO_OFFSET);
        assertNotEquals(IkSolveStatus.SATISFIED, outcome.result().status());
        assertTrue(outcome.actual().position().isFinite());
        for (int index = 0; index < specs.size(); index++) {
            var local = DlsPoseAssertions.localRotation(outcome.pose(), rig.links().get(index));
            DlsFixtures.HingeSpec spec = specs.get(index);
            float q = DlsPoseAssertions.angle(local, spec);
            assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f, "q" + index + "=" + q);
            assertTrue(DlsPoseAssertions.offAxis(local, spec) <= 1.0e-4f,
                    "joint " + index + " rotated off its declared axis");
        }
    }

    @Test
    void hingePinnedByEqualLimitsStaysAtItsBound() {
        List<DlsFixtures.HingeSpec> specs = new ArrayList<>(DlsFixtures.SIX_HINGES);
        DlsFixtures.HingeSpec pinned = specs.get(4);
        specs.set(4, new DlsFixtures.HingeSpec(pinned.offset(), pinned.axis(), pinned.reference(),
                0.3f, 0.3f));
        float[] q = DlsFixtures.KNOWN_ANGLES.clone();
        q[4] = 0.3f;
        DlsFixtures.SixRig rig = DlsFixtures.sixRig(specs, new Matrix4f());
        Outcome outcome = solve(DlsFixtures.asset(DlsFixtures.joints(specs), DlsFixtures.defaultDls(),
                DlsFixtures.NONZERO_OFFSET), rig,
                DlsFixtures.fullPose(DlsFixtures.effectorPose(q)), DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        float measured = DlsPoseAssertions.angle(
                DlsPoseAssertions.localRotation(outcome.pose(), rig.links().get(4)), specs.get(4));
        assertEquals(0.3f, measured, 1.0e-5f);
    }

    @Test
    void translatedRotatedAndUniformlyScaledRootIsSolved() {
        Matrix4f root = new Matrix4f().translation(1.5f, -0.7f, 2.2f)
                .rotate(new Quaternionf().rotationXYZ(0.3f, -0.2f, 0.5f))
                .scale(1.4f, 1.4f, 1.4f);
        DlsFixtures.SixRig rig = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, root);
        Matrix4f expected = new Matrix4f(root).mul(DlsFixtures.effectorMatrix(DlsFixtures.KNOWN_ANGLES));
        IkPose goal = new IkPose(expected.getTranslation(new Vector3f()),
                expected.getUnnormalizedRotation(new Quaternionf()).normalize());
        Outcome outcome = solve(DlsFixtures.defaultAsset(), rig, DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertTrue(DlsPoseAssertions.positionResidual(goal, outcome.actual())
                <= DlsFixtures.POSITION_TOLERANCE);
        assertTrue(DlsPoseAssertions.orientationResidual(goal, outcome.actual())
                <= DlsFixtures.ORIENTATION_TOLERANCE);
        assertHingesLegal(outcome.pose(), rig);
    }

    @Test
    void identityEffectorOffsetSolvesTheDerivedPose() {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES, DlsFixtures.IDENTITY_OFFSET);
        Outcome outcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), DlsFixtures.defaultDls(),
                DlsFixtures.IDENTITY_OFFSET), rig, DlsFixtures.fullPose(goal), DlsFixtures.IDENTITY_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertTrue(DlsPoseAssertions.positionResidual(goal, outcome.actual())
                <= DlsFixtures.POSITION_TOLERANCE);
    }

    @Test
    void tinyWorkBudgetStopsBeforeDoingUnbilledWork() {
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 2, 80, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        Outcome outcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(),
                DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES)),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.BUDGET_EXHAUSTED, outcome.result().status());
        assertTrue(outcome.result().workUnitsReserved() <= 2);
    }

    @Test
    void iterationLimitStopsTheLoop() {
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 2, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        Outcome outcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(),
                DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES)),
                DlsFixtures.NONZERO_OFFSET);
        assertNotEquals(IkSolveStatus.SATISFIED, outcome.result().status());
        assertTrue(outcome.result().iterationsUsed() <= 2);
    }

    @Test
    void rotationStepCapSlowsConvergence() {
        SolverSettings capped = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.01f, 4096, 10, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        SolverSettings free = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 10, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Outcome slow = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), capped,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        Outcome fast = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), free,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertTrue(slow.result().positionResidualBlocks().orElse(1d)
                > fast.result().positionResidualBlocks().orElse(0d),
                "a 0.01 rad step cap must make less progress than 0.6 rad in ten iterations");
    }

    @Test
    void translationStepCapBoundsTheCartesianStep() {
        SolverSettings capped = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 10, 0.05f, 1.0e-3f, 1f,
                DlsFixtures.unitScales(6), "current");
        SolverSettings free = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 10, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Outcome slow = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), capped,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        Outcome fast = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), free,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertTrue(slow.result().positionResidualBlocks().orElse(1d)
                > fast.result().positionResidualBlocks().orElse(0d),
                "a 1e-3 block translation cap must make less progress than 2 block in ten iterations");
    }

    @Test
    void dampingChangesTheStepSize() {
        SolverSettings light = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 12, 0.02f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        SolverSettings heavy = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 12, 40f, 2f, 1f,
                DlsFixtures.unitScales(6), "current");
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Outcome lightOutcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), light,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        Outcome heavyOutcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), heavy,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, lightOutcome.result().status());
        assertNotEquals(IkSolveStatus.SATISFIED, heavyOutcome.result().status(),
                "damping 40 must not converge in twelve steps");
        assertTrue(heavyOutcome.result().workUnitsReserved()
                > lightOutcome.result().iterationsUsed(),
                "heavy damping keeps working without satisfying the task");
    }

    @Test
    void iterationsAndWorkUnitsAreReportedSeparatelyAndStayWithinBudget() {
        Outcome outcome = solve(DlsFixtures.defaultAsset(), DlsFixtures.sixRig(),
                DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES)),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status());
        assertTrue(outcome.result().iterationsUsed() > 0);
        assertTrue(outcome.result().workUnitsReserved() > outcome.result().iterationsUsed(),
                "each accepted step also pays for its line-search probes");
        assertTrue(outcome.result().workUnitsReserved() <= 4096);
    }

    @Test
    void nonIdentityJointFramesAreIncludedInFkAndJacobian() {
        Vector3f axisOne = new Vector3f(0f, 0f, 1f);
        Vector3f axisTwo = new Vector3f(0f, 1f, 0f);
        Quaternionf frameOne = new Quaternionf().rotationXYZ(0.3f, -0.2f, 0.5f);
        Quaternionf frameTwo = new Quaternionf().rotationY(0.4f)
                .mul(new Quaternionf().rotationZ(-0.2f));
        List<JointDefinition> joints = List.of(
                new JointDefinition("j1", cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType.HINGE,
                        cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference.BIND,
                        frameOne, new Vector3f(axisOne), new Vector3f(1f, 0f, 0f), -1.5f, 1.5f,
                        null, null, 0f, null, null),
                new JointDefinition("j2", cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType.HINGE,
                        cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference.BIND,
                        frameTwo, new Vector3f(axisTwo), new Vector3f(1f, 0f, 0f), -1.5f, 1.5f,
                        null, null, 0f, null, null));
        List<DlsFixtures.HingeSpec> specs = List.of(
                new DlsFixtures.HingeSpec(new Vector3f(0f, 0f, 0f), axisOne, new Vector3f(1f, 0f, 0f),
                        -1.5f, 1.5f),
                new DlsFixtures.HingeSpec(new Vector3f(0.7f, 0.2f, 0.1f), axisTwo,
                        new Vector3f(1f, 0f, 0f), -1.5f, 1.5f));
        DlsFixtures.SixRig rig = DlsFixtures.sixRig(specs, new Matrix4f());
        float[] q = { 0.4f, -0.6f };
        Matrix4f expected = new Matrix4f();
        expected.translate(specs.get(0).offset());
        expected.rotate(frameRotation(frameOne, axisOne, q[0]));
        expected.translate(specs.get(1).offset());
        expected.rotate(frameRotation(frameTwo, axisTwo, q[1]));
        expected.translate(DlsFixtures.TIP_OFFSET);
        expected.translate(DlsFixtures.NONZERO_OFFSET.position());
        expected.rotate(DlsFixtures.NONZERO_OFFSET.orientation());
        IkPose goal = new IkPose(expected.getTranslation(new Vector3f()),
                expected.getUnnormalizedRotation(new Quaternionf()).normalize());
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 120, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(2), "current");
        Outcome outcome = solve(DlsFixtures.asset(joints, settings, DlsFixtures.NONZERO_OFFSET),
                rig, DlsFixtures.fullPose(goal), DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertTrue(DlsPoseAssertions.positionResidual(goal, outcome.actual())
                <= DlsFixtures.POSITION_TOLERANCE);
        assertTrue(DlsPoseAssertions.orientationResidual(goal, outcome.actual())
                <= DlsFixtures.ORIENTATION_TOLERANCE);
        Quaternionf firstLocal = DlsPoseAssertions.localRotation(outcome.pose(), rig.links().get(0));
        Quaternionf secondLocal = DlsPoseAssertions.localRotation(outcome.pose(), rig.links().get(1));
        assertEquals(q[0], angleInFrame(firstLocal, frameOne, axisOne), 1.0e-3f);
        assertEquals(q[1], angleInFrame(secondLocal, frameTwo, axisTwo), 1.0e-3f);
    }

    @Test
    void variableScalesAndCharacteristicLengthAreHonoured() {
        IkPose goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        float[] scales = { 0.3f, 2f, 0.5f, 1.5f, 1f, 0.7f };
        SolverSettings scaled = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 160, 0.05f, 2f, 0.5f, scales,
                "current");
        Outcome scaledOutcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), scaled,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, scaledOutcome.result().status(),
                String.valueOf(scaledOutcome.result().diagnostics()));

        SolverSettings longer = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 160, 0.05f, 2f, 4f,
                DlsFixtures.unitScales(6), "current");
        Outcome longerOutcome = solve(DlsFixtures.asset(DlsFixtures.sixJoints(), longer,
                DlsFixtures.NONZERO_OFFSET), DlsFixtures.sixRig(), DlsFixtures.fullPose(goal),
                DlsFixtures.NONZERO_OFFSET);
        assertEquals(IkSolveStatus.SATISFIED, longerOutcome.result().status(),
                String.valueOf(longerOutcome.result().diagnostics()));
    }

    private static Quaternionf frameRotation(Quaternionf frame, Vector3f axis, float q) {
        return new Quaternionf(frame)
                .mul(new Quaternionf().rotationAxis(q, axis))
                .mul(new Quaternionf(frame).conjugate()).normalize();
    }

    /** Extracts q by measuring the reference direction after undoing the joint frame. */
    private static float angleInFrame(Quaternionf local, Quaternionf frame, Vector3f axis) {
        Quaternionf inFrame = new Quaternionf(frame).conjugate().mul(local).mul(frame).normalize();
        Vector3f reference = axisApproximateReference(axis);
        Vector3f measured = inFrame.transform(new Vector3f(reference));
        float sin = measured.dot(new Vector3f(axis).cross(reference));
        float cos = measured.dot(reference);
        return (float) Math.atan2(sin, cos);
    }

    private static Vector3f axisApproximateReference(Vector3f axis) {
        return Math.abs(axis.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(1f, 0f, 0f);
    }

    // ------------------------------------------------------------------

    record Outcome(IkPose actual, IkSolveResult result, RuntimeIkFixtures.TestPose pose) {
    }

    private static Outcome solve(IkAssetDefinition definition, DlsFixtures.SixRig rig,
            IkTargetInput input, IkPose offset) {
        IkBindResult bound = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            assertTrue(runtime.setChainTarget("arm", input));
            IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();
            IkPose actual = DlsPoseAssertions.effectorPose(pose, rig.tip(), offset);
            return new Outcome(actual, result, pose);
        }
    }

    private static void assertHingesLegal(RuntimeIkFixtures.TestPose pose, DlsFixtures.SixRig rig) {
        for (int index = 0; index < DlsFixtures.SIX_HINGES.size(); index++) {
            // Chains with a custom spec list are checked by their own tests.
            if (rig.links().size() != DlsFixtures.SIX_HINGES.size()) {
                continue;
            }
            DlsFixtures.HingeSpec spec = DlsFixtures.SIX_HINGES.get(index);
            Bone bone = rig.links().get(index);
            var local = DlsPoseAssertions.localRotation(pose, bone);
            float q = DlsPoseAssertions.angle(local, spec);
            assertTrue(q >= spec.min() - 1.0e-4f && q <= spec.max() + 1.0e-4f,
                    "joint " + (index + 1) + " q=" + q);
            assertEquals(0f, DlsPoseAssertions.offAxis(local, spec), 1.0e-4f);
        }
    }
}
