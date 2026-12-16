package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRuntimeHingeTest {

    private static final Vector3f Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3f X = new Vector3f(1f, 0f, 0f);

    private static void assertMatrixEquals(Matrix4f expected, Matrix4f actual, float tolerance) {
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                assertEquals(expected.get(column, row), actual.get(column, row), tolerance,
                        "matrix element (" + column + "," + row + ")");
            }
        }
    }

    private static IkRuntime runtime(RuntimeIkFixtures.OneLinkRig one, JointDefinition joint,
            HingeSolvers.Provider provider) {
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.oneLinkHingeAsset(provider.id(), joint),
                one.skeleton(), one.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return IkRuntime.create(bound.rig().orElseThrow(), registry);
    }

    @Test
    void changedAuthoredBaseReprojectsTheHistoricalHingeCorrection() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X, -0.5f, 0.5f);
        HingeSolvers.Mode[] mode = { HingeSolvers.Mode.PURE };
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0.4f), () -> mode[0]);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult first = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, first.status());

            pose.setBaseLocal(one.base(), new Transform().translate(1f, 2f, 3f)
                    .mul(new Quaternionf().rotationY(0.4f)).scale(2f, 2f, 2f));
            mode[0] = HingeSolvers.Mode.THROW;
            IkSolveResult failed = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, failed.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition());

            Transform finalLocal = pose.readBaseLocal(one.base(), new Transform())
                    .mul(pose.correctionCopy(one.base()));
            Transform expected = new Transform().translate(1f, 2f, 3f)
                    .mul(new Quaternionf().rotationY(0.5f)).scale(2f, 2f, 2f);
            assertMatrixEquals(expected.transform(), finalLocal.transform(), 1.0e-4f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void noHistoryBaseIsProjectedIntoLimitsAndLosesOffAxisAuthoredRotation() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X, -0.5f, 0.5f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0f), () -> HingeSolvers.Mode.THROW);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        pose.setBaseLocal(one.base(), new Transform().translate(1f, 2f, 3f)
                .mul(new Quaternionf().rotationY(2f))
                .mul(new Quaternionf().rotationX(0.3f))
                .scale(2f, 2f, 2f));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());

            Transform finalLocal = pose.readBaseLocal(one.base(), new Transform())
                    .mul(pose.correctionCopy(one.base()));
            Transform expected = new Transform().translate(1f, 2f, 3f)
                    .mul(new Quaternionf().rotationY(0.5f)).scale(2f, 2f, 2f);
            assertMatrixEquals(expected.transform(), finalLocal.transform(), 1.0e-4f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void sixIndependentHingesStayPureAndInsideTheirLimits() {
        RuntimeIkFixtures.SixHingeRig rig = RuntimeIkFixtures.sixHingeRig();
        java.util.List<JointDefinition> joints = RuntimeIkFixtures.sixHingeJoints();
        Map<String, Float> angles = Map.of("j1", 0.4f, "j2", -0.7f, "j3", 0.9f,
                "j4", 1.2f, "j5", 0.5f, "j6", -1.0f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge", angles,
                () -> HingeSolvers.Mode.PURE);
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.sixHingeAsset(provider.id(), joints),
                rig.skeleton(), rig.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));

        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        pose.setBaseLocal(rig.links().get(3), new Transform().translate(1f, 0f, 0f)
                .mul(new Quaternionf().rotationY(0.6f)));
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), registry);
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("arm");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), () -> String.valueOf(result.diagnostics()));
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, result.poseDisposition());

            for (int index = 0; index < rig.links().size(); index++) {
                org.joml.Vector3f axis = joints.get(index).axis();
                Quaternionf frame = joints.get(index).frameOrientation();
                Quaternionf bindRotation = pose.readBindLocal(rig.links().get(index), new Transform())
                        .getRotation();
                Quaternionf expected = new Quaternionf(bindRotation)
                        .mul(frame)
                        .mul(new Quaternionf().rotationAxis(angles.get("j" + (index + 1)), axis))
                        .mul(new Quaternionf(frame).conjugate());
                Transform baseLocal = pose.readBaseLocal(rig.links().get(index), new Transform());
                Transform actual = baseLocal.copy().mul(pose.correctionCopy(rig.links().get(index)));
                Transform expectedTransform = new Transform().translate(baseLocal.getPosition()).mul(expected);
                assertMatrixEquals(expectedTransform.transform(), actual.transform(), 1.0e-4f);
                assertEquals(pose.readBaseLocal(rig.links().get(index), new Transform()).getPosition().x,
                        actual.getPosition().x, 1.0e-5f);
                assertEquals(pose.readBaseLocal(rig.links().get(index), new Transform()).getPosition().y,
                        actual.getPosition().y, 1.0e-5f);
                assertEquals(pose.readBaseLocal(rig.links().get(index), new Transform()).getPosition().z,
                        actual.getPosition().z, 1.0e-5f);
            }
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonUniformSkeletonTransformAtEvaluateRejectsTheChainWithoutWriting() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X,
                (float) -Math.PI / 2f, (float) Math.PI / 2f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0.4f), () -> HingeSolvers.Mode.PURE);
        IkRuntime runtime = runtime(one, joint, provider);
        one.skeleton().setTransform(new Transform().scale(2f, 1f, 1f));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic.Code
                            .INVALID_VALUE), () -> String.valueOf(result.diagnostics()));
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void nonUniformAncestorBaseFrameAtEvaluateRejectsTheChainWithoutWriting() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X,
                (float) -Math.PI / 2f, (float) Math.PI / 2f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0.4f), () -> HingeSolvers.Mode.PURE);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        pose.setBaseLocal(one.rig(), new Transform().scale(2f, 1f, 1f));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.INVALID_INPUT, result.status());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertTrue(pose.correctionCopy(one.base()).isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void offAxisCandidateIsRejectedAndTheBaseIsProjectedIntoAPureHingePose() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X,
                (float) -Math.PI / 2f, (float) Math.PI / 2f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0.4f), () -> HingeSolvers.Mode.OFF_AXIS);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());
            assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic.Code
                            .INVALID_CORRECTION), () -> String.valueOf(result.diagnostics()));
            Transform finalLocal = pose.readBaseLocal(one.base(), new Transform())
                    .mul(pose.correctionCopy(one.base()));
            assertMatrixEquals(new Matrix4f(), finalLocal.transform(), 1.0e-4f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void outOfLimitCandidateIsRejectedRatherThanWritten() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X,
                (float) -Math.PI / 2f, (float) Math.PI / 2f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 2.0f), () -> HingeSolvers.Mode.PURE);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE, result.poseDisposition());
            assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic.Code
                            .LIMIT_VIOLATION), () -> String.valueOf(result.diagnostics()));
            Transform finalLocal = pose.readBaseLocal(one.base(), new Transform())
                    .mul(pose.correctionCopy(one.base()));
            assertMatrixEquals(new Matrix4f(), finalLocal.transform(), 1.0e-4f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void hingeCandidateBecomesBaseInverseTimesDesiredLocalWithoutTouchingTranslationOrScale() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        JointDefinition joint = RuntimeIkFixtures.hinge("base", new Quaternionf(), Y, X,
                (float) -Math.PI / 2f, (float) Math.PI / 2f);
        HingeSolvers.Provider provider = new HingeSolvers.Provider("test:hinge",
                Map.of("base", 0.9f), () -> HingeSolvers.Mode.PURE);
        IkRuntime runtime = runtime(one, joint, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        Quaternionf authored = new Quaternionf().rotationY(0.3f);
        pose.setBaseLocal(one.base(), new Transform().translate(1f, 2f, 3f).mul(authored).scale(2f, 2f, 2f));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(pose).results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), () -> String.valueOf(result.diagnostics()));
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE, result.poseDisposition());

            Transform finalLocal = pose.readBaseLocal(one.base(), new Transform())
                    .mul(pose.correctionCopy(one.base()));
            Transform expected = new Transform().translate(1f, 2f, 3f)
                    .mul(new Quaternionf().rotationY(0.9f)).scale(2f, 2f, 2f);
            assertMatrixEquals(expected.transform(), finalLocal.transform(), 1.0e-4f);
        } finally {
            runtime.close();
        }
    }
}
