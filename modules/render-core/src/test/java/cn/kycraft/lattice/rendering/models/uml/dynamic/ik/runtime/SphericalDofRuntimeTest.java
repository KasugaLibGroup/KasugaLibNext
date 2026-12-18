package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class SphericalDofRuntimeTest {
    private static final DofAxisLimit LOCKED = new DofAxisLimit(DofState.LOCKED, 0f, 0f);
    private static final DofAxisLimit FREE = new DofAxisLimit(DofState.FREE, 0f, 0f);
    private static final Quaternionf FRAME = new Quaternionf().rotationZYX(0.15f, -0.2f, 0.12f);

    private static DofAxisLimit limited(float min, float max) {
        return new DofAxisLimit(DofState.LIMITED, min, max);
    }

    private static JointDefinition spherical(String role, RotationDofLimits rotation, Quaternionf frame) {
        return new JointDefinition(role, JointType.FREE_ROTATION, null, frame, null, null,
                0f, 0f, null, null, 0f, null, null, new JointDofLimits(rotation, null));
    }

    private static List<JointDefinition> joints(RotationDofLimits rotation, int count) {
        List<JointDefinition> joints = new ArrayList<>(DlsFixtures.sixJoints().subList(0, count));
        joints.set(0, spherical("j1", rotation, FRAME));
        return joints;
    }

    private static SolverSettings settings(List<JointDefinition> joints, int iterations, float step) {
        int n = joints.stream().mapToInt(j -> j.resolveDof().rotationCount()).sum();
        float[] scales = DlsFixtures.unitScales(n);
        // Deliberately distinct per-variable scales.
        for (int i = 0; i < n; i++) { scales[i] = 0.7f + i * 0.2f; }
        return DlsFixtures.dlsSettings(2e-5f, 2e-5f, step, 4096, iterations,
                0.02f, 2f, 1f, scales, "current");
    }

    private static DlsFixtures.SixRig rig(int count) {
        return DlsFixtures.sixRig(DlsFixtures.SIX_HINGES.subList(0, count), new Matrix4f());
    }

    /** Independent literal FK, including joint frame conjugation and effector offset. */
    private static IkPose goal(List<JointDefinition> joints, float[] q) {
        Matrix4f matrix = new Matrix4f();
        int variable = 0;
        for (int i = 0; i < joints.size(); i++) {
            matrix.translate(DlsFixtures.SIX_HINGES.get(i).offset());
            JointDefinition joint = joints.get(i);
            if (joint.dof() != null) {
                Vector3f xyz = new Vector3f();
                for (int axis = 0; axis < 3; axis++) {
                    if (joint.dof().rotation().axis(axis).state() != DofState.LOCKED) {
                        xyz.setComponent(axis, q[variable++]);
                    }
                }
                matrix.rotate(joint.frameOrientation()).rotateZ(xyz.z).rotateY(xyz.y).rotateX(xyz.x)
                        .rotate(new Quaternionf(joint.frameOrientation()).conjugate());
            } else {
                matrix.rotate(q[variable++], joint.axis());
            }
        }
        matrix.translate(DlsFixtures.TIP_OFFSET).translate(DlsFixtures.NONZERO_OFFSET.position());
        return new IkPose(matrix.getTranslation(new Vector3f()), matrix.getUnnormalizedRotation(new Quaternionf()).normalize());
    }

    private static BoundIkRig bind(DlsFixtures.SixRig rig, List<JointDefinition> joints, SolverSettings settings) {
        var result = IkRigBinder.bind(DlsFixtures.asset(joints, settings, DlsFixtures.NONZERO_OFFSET),
                rig.skeleton(), rig.bindings());
        assertTrue(result.isSuccess(), result.diagnostics().toString());
        return result.rig().orElseThrow();
    }

    private static float[] solve(List<JointDefinition> joints, float[] known) {
        var rig = rig(joints.size());
        var settings = settings(joints, 300, 0.2f);
        var bound = bind(rig, joints, settings);
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, known)));
            var result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertTrue(result.positionResidualBlocks().orElseThrow() <= settings.positionTolerance());
            assertTrue(result.orientationResidualRadians().orElseThrow() <= settings.orientationTolerance());
            var model = SphericalJointModel.from(pose.readBindLocal(rig.links().get(0), new Transform()), joints.get(0));
            var local = pose.readBaseLocal(rig.links().get(0), new Transform()).getRotation()
                    .mul(pose.readCorrection(rig.links().get(0), new Transform()).getRotation()).normalize();
            Vector3f xyz = model.extractAngles(local, new Vector3f());
            for (int axis = 0; axis < 3; axis++) {
                var limit = joints.get(0).dof().rotation().axis(axis);
                if (limit.state() == DofState.LOCKED) { assertEquals(0f, xyz.get(axis), 2e-5f); }
                if (limit.state() == DofState.LIMITED) {
                    assertTrue(xyz.get(axis) >= limit.min() - 2e-5f && xyz.get(axis) <= limit.max() + 2e-5f);
                }
            }
            return new float[] {xyz.x, xyz.y, xyz.z};
        }
    }

    @Test void twoLimitedAxesAndOneLockedAxisConvergeIncludingBoxCorners() {
        var rotation = new RotationDofLimits(limited(-0.6f, 0.7f), limited(-0.5f, 0.65f), LOCKED);
        var joints = joints(rotation, 1);
        for (float[] q : new float[][] {{0.3f, -0.35f}, {-0.6f, -0.5f}, {0.7f, 0.65f}}) {
            float[] actual = solve(joints, q);
            assertEquals(q[0], actual[0], 5e-5f);
            assertEquals(q[1], actual[1], 5e-5f);
        }
    }

    @Test void threeFreeAxesAreDeterministicAndMixedChainConverges() {
        var rotation = new RotationDofLimits(FREE, FREE, FREE);
        var one = joints(rotation, 1);
        float[] q = {0.35f, -0.4f, 0.55f};
        assertArrayEquals(solve(one, q), solve(one, q), 0f);
        solve(joints(rotation, 3), new float[] {0.3f, -0.35f, 0.45f, -0.4f, 0.55f});
    }

    @Test void allThreeLimitedAxesRespectIndependentBounds() {
        var rotation = new RotationDofLimits(limited(-0.5f, 0.6f), limited(-0.7f, 0.4f), limited(-0.8f, 0.9f));
        solve(joints(rotation, 1), new float[] {-0.5f, 0.4f, 0.9f});
        var rig = rig(1);
        var joints = joints(rotation, 1);
        var bound = bind(rig, joints, settings(joints, 150, 0.1f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var chain = bound.chains().get(0);
        try (var solver = new DlsSolverProvider().create(chain)) {
            solver.solve(new IkSolveRequest(chain, DlsFixtures.fullPose(goal(joints, new float[] {1.2f, -1.1f, 1.4f})),
                    chain.definition().solver(), 4096), pose, pose);
            Vector3f angles = SphericalJointModel.from(new Transform(), joints.get(0)).extractAngles(
                    pose.readCorrection(rig.links().get(0), new Transform()).getRotation(), new Vector3f());
            for (int axis = 0; axis < 3; axis++) {
                var limit = rotation.axis(axis);
                assertTrue(angles.get(axis) >= limit.min() - 2e-5f && angles.get(axis) <= limit.max() + 2e-5f);
            }
        }
    }

    @Test void stepUsesThePerJointVectorNormAndProjectsEveryAxis() {
        var joints = joints(new RotationDofLimits(FREE, FREE, FREE), 1);
        var rig = rig(1);
        var chain = bind(rig, joints, settings(joints, 1, 0.1f)).chains().get(0);
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (var solver = new DlsSolverProvider().create(chain)) {
            var attempt = solver.solve(new IkSolveRequest(chain, DlsFixtures.orientationOnly(
                    goal(joints, new float[] {0.8f, 0.7f, 0.6f})), chain.definition().solver(), 4096), pose, pose);
            assertEquals(1, attempt.iterationsUsed());
            Vector3f angles = SphericalJointModel.from(new Transform(), joints.get(0)).extractAngles(
                    pose.readCorrection(rig.links().get(0), new Transform()).getRotation(), new Vector3f());
            assertEquals(0.1f, angles.length(), 2e-6f);
            assertTrue(Math.abs(angles.x) > 0.01f && Math.abs(angles.y) > 0.01f && Math.abs(angles.z) > 0.01f);
        }
        var limited = joints(new RotationDofLimits(limited(-0.2f, 0.3f), limited(-0.4f, 0.5f), LOCKED), 1);
        var kinematics = DlsChainKinematics.capture(bind(rig, limited, settings(limited, 20, 0.1f)).chains().get(0), pose);
        assertArrayEquals(new float[] {0.3f, -0.4f}, kinematics.project(new float[] {0.9f, -0.8f}, new float[2]), 0f);
        assertArrayEquals(new float[] {0.2f, -0.3f}, kinematics.project(
                new float[] {0.2f + (float) (2 * Math.PI), -0.3f - (float) (2 * Math.PI)}, new float[2]), 5e-7f);
    }

    @Test void gimbalIntervalsWarnWithoutChangingLimitsAndNearSingularTargetsConverge() {
        float halfPi = (float) (Math.PI / 2);
        for (var y : List.of(limited(-halfPi, 0.4f), limited(-0.4f, halfPi), FREE)) {
            var joints = joints(new RotationDofLimits(FREE, y, FREE), 1);
            var rig = rig(1);
            var result = IkRigBinder.bind(DlsFixtures.asset(joints, settings(joints, 300, 0.1f), DlsFixtures.NONZERO_OFFSET),
                    rig.skeleton(), rig.bindings());
            assertTrue(result.isSuccess(), result.diagnostics().toString());
            assertTrue(result.diagnostics().stream().anyMatch(d -> d.severity() == IkDiagnostic.Severity.WARNING
                    && d.code() == IkDiagnostic.Code.GIMBAL_LOCK));
            assertEquals(y, result.rig().orElseThrow().chains().get(0).definition().links().get(0).dof().rotation().y());
        }
        for (float degrees : new float[] {89f, -89f, 90f, -90f}) {
            solve(joints(new RotationDofLimits(FREE, FREE, FREE), 1),
                    new float[] {0.2f, (float) Math.toRadians(degrees), -0.3f});
        }
    }

    @Test void snapshotAndKeepLastValidRetainMultiAxisPostureWithAuthoredBase() {
        var joints = joints(new RotationDofLimits(limited(-0.8f, 0.8f), limited(-0.7f, 0.7f), LOCKED), 1);
        var rig = rig(1);
        var bound = bind(rig, joints, settings(joints, 220, 0.15f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        pose.setBaseLocal(rig.links().get(0), new Transform().mul(new Quaternionf().rotationXYZ(0.2f, -0.1f, 0.25f)));
        IkRuntimeSnapshot saved;
        Quaternionf committed;
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, new float[] {0.4f, -0.35f})));
            assertEquals(IkSolveStatus.SATISFIED, runtime.evaluate(pose).result("arm").orElseThrow().status());
            saved = runtime.snapshot();
            committed = saved.lastCommittedCorrections().get("j1").orientation();
            runtime.setChainTarget("arm", DlsFixtures.fullPose(new IkPose(new Vector3f(50, 40, 30), new Quaternionf())));
            var failed = runtime.evaluate(pose).result("arm").orElseThrow();
            assertNotEquals(IkSolveStatus.SATISFIED, failed.status());
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, failed.poseDisposition());
            assertRotation(committed, pose.readCorrection(rig.links().get(0), new Transform()).getRotation());
        }
        var fresh = new RuntimeIkFixtures.TestPose(rig.skeleton());
        fresh.setBaseLocal(rig.links().get(0), pose.readBaseLocal(rig.links().get(0), new Transform()));
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            var result = runtime.restore(saved, fresh).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertRotation(committed, runtime.snapshot().lastCommittedCorrections().get("j1").orientation());
            var noTarget = new IkRuntimeSnapshot(1, java.util.Map.of(), java.util.Map.of(), saved.chainEnabled(),
                    saved.lastCommittedCorrections());
            assertEquals(IkSolveStatus.NO_TARGET, runtime.restore(noTarget, fresh).result("arm").orElseThrow().status());
            assertRotation(committed, runtime.snapshot().lastCommittedCorrections().get("j1").orientation());
        }
    }

    @Test void maxDofCountsVariablesAndGeometryGateCoversSphericalJoints() {
        List<JointDefinition> joints = new ArrayList<>();
        for (int i = 0; i < 11; i++) { joints.add(spherical("j" + (i + 1), new RotationDofLimits(FREE, FREE, FREE), FRAME)); }
        var definition = DlsFixtures.asset(joints, settings(joints, 20, 0.1f), DlsFixtures.NONZERO_OFFSET);
        assertTrue(DlsSolverProvider.validate(definition.chains().get(0)).contains("at most 32 compiled DOF, chain has 33"));
        var dummy = rig(1).links().get(0);
        assertThrows(IllegalArgumentException.class, () -> new DlsSolverProvider().create(
                new BoundIkChain(definition.chains().get(0), "arm", dummy, List.of(dummy), dummy, java.util.Optional.empty())));
        var sphere = joints(new RotationDofLimits(FREE, FREE, FREE), 1);
        var skew = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES.subList(0, 1), new Matrix4f().scale(1, 2, 1));
        var result = IkRigBinder.bind(DlsFixtures.asset(sphere, settings(sphere, 20, 0.1f), DlsFixtures.NONZERO_OFFSET),
                skew.skeleton(), skew.bindings());
        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().get(0).message().contains("uniform"));
    }

    @Test void otherTwoAxisPairsAndAllPresetsUseTheExplicitEulerBox() {
        for (var rotation : List.of(new RotationDofLimits(limited(-0.6f, 0.7f), LOCKED, limited(-0.5f, 0.65f)),
                new RotationDofLimits(LOCKED, limited(-0.6f, 0.7f), limited(-0.5f, 0.65f)))) {
            solve(joints(rotation, 1), new float[] {0.35f, -0.3f});
        }
        for (JointType type : JointType.values()) {
            if (type == JointType.HINGE) { continue; }
            var joint = new JointDefinition("j1", type, null, FRAME, type == JointType.PRISMATIC ? new Vector3f(1, 0, 0) : null, null, 0f, 0f, null, null,
                    0f, null, null, new JointDofLimits(new RotationDofLimits(FREE, FREE, LOCKED), null));
            solve(List.of(joint), new float[] {0.35f, -0.3f});
        }
    }

    @Test void zeroRotationStepCannotMoveAndRuntimeRejectsChangedUnsupportedGeometry() {
        var joints = joints(new RotationDofLimits(FREE, FREE, FREE), 1);
        var rig = rig(1);
        var bound = bind(rig, joints, settings(joints, 20, 0f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var chain = bound.chains().get(0);
        try (var solver = new DlsSolverProvider().create(chain)) {
            var attempt = solver.solve(new IkSolveRequest(chain, DlsFixtures.fullPose(goal(joints,
                    new float[] {0.3f, -0.2f, 0.4f})), chain.definition().solver(), 4096), pose, pose);
            assertEquals(0, attempt.iterationsUsed());
            assertRotation(new Quaternionf(), pose.readCorrection(rig.links().get(0), new Transform()).getRotation());
        }
        pose.setBaseLocal(rig.links().get(0), new Transform().scale(1, 2, 1));
        int writes = pose.correctionWrites();
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, new float[] {0.3f, -0.2f, 0.4f})));
            assertEquals(IkSolveStatus.INVALID_INPUT, runtime.evaluate(pose).result("arm").orElseThrow().status());
            assertEquals(writes, pose.correctionWrites());
        }
    }

    @Test void runtimeRejectsBackendCorrectionsOutsideTheBoxAndOnLockedAxes() {
        var joints = joints(new RotationDofLimits(limited(-0.5f, 0.5f), limited(-0.6f, 0.6f), LOCKED), 1);
        var rig = rig(1);
        var bound = bind(rig, joints, settings(joints, 20, 0.1f));
        for (Vector3f illegal : List.of(new Vector3f(0.8f, 0.2f, 0f), new Vector3f(0.2f, 0.8f, 0f),
                new Vector3f(0.2f, 0.3f, 0.2f))) {
            var registry = IkSolverRegistry.empty().with(new IkSolverProvider() {
                public String id() { return DlsSolverProvider.ID; }
                public java.util.Set<IkCapability> capabilities() { return new DlsSolverProvider().capabilities(); }
                public IkSolver create(BoundIkChain chain) {
                    return new IkSolver() {
                        public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
                            var model = SphericalJointModel.from(new Transform(), joints.get(0));
                            candidate.setCorrection(rig.links().get(0), model.correction(new Transform(), illegal));
                            candidate.refreshFrom(chain.root());
                            return new IkSolveAttempt(IkSolveStatus.SATISFIED, 1, 1, List.of());
                        }
                        public void close() {}
                    };
                }
            });
            var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
            try (var runtime = IkRuntime.create(bound, registry)) {
                runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, new float[] {0.2f, 0.3f})));
                var result = runtime.evaluate(pose).result("arm").orElseThrow();
                assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                assertTrue(result.diagnostics().stream().anyMatch(d -> d.code() == IkDiagnostic.Code.LIMIT_VIOLATION));
                assertTrue(runtime.snapshot().lastCommittedCorrections().isEmpty());
                assertRotation(new Quaternionf(), pose.readCorrection(rig.links().get(0), new Transform()).getRotation());
            }
        }
    }

    @Test void sphericalAndMixedJacobiansMatchIndependentFiniteDifferences() {
        var joints = joints(new RotationDofLimits(FREE, FREE, FREE), 3);
        var rig = rig(3);
        var kinematics = DlsChainKinematics.capture(bind(rig, joints, settings(joints, 200, 0.1f)).chains().get(0),
                new RuntimeIkFixtures.TestPose(rig.skeleton()));
        assertEquals(5, kinematics.dofCount());
        assertEquals(3, kinematics.jointCount());
        for (float[] q : new float[][] {new float[5], {0.3f, -0.5f, 0.4f, -0.2f, 0.45f}, {0.2f, 1.55f, -0.3f, 0.4f, -0.2f}}) {
            float[] position = kinematics.positionJacobian(q), orientation = kinematics.orientationJacobian(q);
            assertEquals(0f, kinematics.effectorPosition(q, new Vector3f()).distance(goal(joints, q).position()), 2e-6f);
            for (int i = 0; i < q.length; i++) {
                float[] plus = q.clone(), minus = q.clone();
                plus[i] += 0.001f; minus[i] -= 0.001f;
                IkPose a = goal(joints, plus), b = goal(joints, minus);
                Vector3f dp = a.position().sub(b.position()).div(0.002f);
                Vector3f dr = IkSo3.rotationVector(a.orientation(), b.orientation(), new Vector3f()).div(0.002f);
                for (int axis = 0; axis < 3; axis++) {
                    assertEquals(dp.get(axis), position[axis * q.length + i], 0.003f);
                    assertEquals(dr.get(axis), orientation[axis * q.length + i], 0.003f);
                }
            }
        }
    }

    private static void assertRotation(Quaternionf expected, Quaternionf actual) {
        assertEquals(0f, IkSo3.rotationVector(expected, actual, new Vector3f()).length(), 2e-5f);
    }
}
