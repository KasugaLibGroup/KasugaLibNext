package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class TranslationDofRuntimeTest {
    private static final DofAxisLimit LOCKED = new DofAxisLimit(DofState.LOCKED, 0, 0);
    private static final DofAxisLimit FREE = new DofAxisLimit(DofState.FREE, 0, 0);
    private static final DofAxisLimit LIMITED = new DofAxisLimit(DofState.LIMITED, -0.8f, 0.9f);
    private static final Quaternionf FRAME = new Quaternionf().rotationZYX(0.3f, -0.2f, 0.15f);

    private static JointDefinition joint(String role, RotationDofLimits rotation, TranslationDofLimits translation) {
        return new JointDefinition(role, JointType.FREE_ROTATION, null, FRAME, null, null,
                0, 0, null, null, 0, null, null, new JointDofLimits(rotation, translation));
    }

    private static JointDefinition mixed() {
        return joint("j1", new RotationDofLimits(LOCKED, LOCKED, LIMITED),
                new TranslationDofLimits(LIMITED, LOCKED, LOCKED));
    }

    private static JointDefinition slide() {
        return new JointDefinition("j1", JointType.PRISMATIC, null, FRAME, new Vector3f(1, 0, 0), null,
                -0.8f, 0.9f, null, null, 0, null, null);
    }

    private static SolverSettings settings(List<JointDefinition> joints, int iterations, float rotStep, float moveStep) {
        int n = joints.stream().mapToInt(j -> j.resolveDof().activeCount()).sum();
        return DlsFixtures.dlsSettings(2e-5f, 2e-5f, rotStep, 4096, iterations, 0.02f,
                moveStep, 1f, DlsFixtures.unitScales(n), "current");
    }

    private static DlsFixtures.SixRig rig(int count) {
        return DlsFixtures.sixRig(DlsFixtures.SIX_HINGES.subList(0, count), new Matrix4f());
    }

    private static BoundIkRig bind(DlsFixtures.SixRig rig, List<JointDefinition> joints, SolverSettings settings) {
        var result = IkRigBinder.bind(DlsFixtures.asset(joints, settings, DlsFixtures.NONZERO_OFFSET),
                rig.skeleton(), rig.bindings());
        assertTrue(result.isSuccess(), result.diagnostics().toString());
        return result.rig().orElseThrow();
    }

    /** Literal independent FK: joint-frame translation precedes joint-frame rotation; no production model calls. */
    private static IkPose goal(List<JointDefinition> joints, float[] values) {
        Matrix4f matrix = new Matrix4f();
        int variable = 0;
        for (int i = 0; i < joints.size(); i++) {
            matrix.translate(DlsFixtures.SIX_HINGES.get(i).offset());
            JointDefinition joint = joints.get(i);
            if (joint.dof() == null && joint.type() == JointType.HINGE) {
                matrix.rotate(values[variable++], joint.axis());
                continue;
            }
            Vector3f rotation = new Vector3f(), translation = new Vector3f();
            if (joint.dof() == null) {
                translation.set(joint.axis()).mul(values[variable++]);
            } else {
                if (joint.dof().rotation() != null) {
                    for (int axis = 0; axis < 3; axis++) {
                        if (joint.dof().rotation().axis(axis).state() != DofState.LOCKED) {
                            rotation.setComponent(axis, values[variable++]);
                        }
                    }
                }
                if (joint.dof().translation() != null) {
                    for (int axis = 0; axis < 3; axis++) {
                        if (joint.dof().translation().axis(axis).state() != DofState.LOCKED) {
                            translation.setComponent(axis, values[variable++]);
                        }
                    }
                }
            }
            matrix.translate(joint.frameOrientation().transform(translation)).rotate(joint.frameOrientation())
                    .rotateZ(rotation.z).rotateY(rotation.y).rotateX(rotation.x)
                    .rotate(new Quaternionf(joint.frameOrientation()).conjugate());
        }
        matrix.translate(DlsFixtures.TIP_OFFSET).translate(DlsFixtures.NONZERO_OFFSET.position());
        return new IkPose(matrix.getTranslation(new Vector3f()), matrix.getUnnormalizedRotation(new Quaternionf()).normalize());
    }

    @Test void prismaticSlideConvergesIncludingBothLimitBoundariesWithRotationStepZero() {
        var joints = List.of(slide());
        for (float q : new float[] {-0.8f, -0.35f, 0.45f, 0.9f}) {
            var rig = rig(1);
            var settings = settings(joints, 150, 0f, 0.08f);
            var bound = bind(rig, joints, settings);
            var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
            try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
                runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, new float[] {q})));
                var result = runtime.evaluate(pose).result("arm").orElseThrow();
                assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
                assertTrue(result.positionResidualBlocks().orElseThrow() <= settings.positionTolerance());
                float actual = new JointDofModel(new Transform(), slide()).extractSeed(new Transform(),
                        pose.readCorrection(rig.links().get(0), new Transform()), null)[0];
                assertEquals(q, actual, 2e-5f);
                assertTrue(actual >= -0.8f && actual <= 0.9f);
            }
        }
    }

    @Test void mixedJointHasTwoVariablesAndConvergesWithIndependentRotationAndTranslation() {
        var joints = List.of(mixed());
        var rig = rig(1);
        var bound = bind(rig, joints, settings(joints, 200, 0.15f, 0.08f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var kinematics = DlsChainKinematics.capture(bound.chains().get(0), pose);
        assertEquals(2, kinematics.dofCount());
        assertEquals(1, mixed().resolveDof().rotationCount());
        assertEquals(1, mixed().resolveDof().translationCount());
        assertFalse(kinematics.isTranslation(0));
        assertTrue(kinematics.isTranslation(1));
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(goal(joints, new float[] {0.4f, -0.35f})));
            var result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertArrayEquals(new float[] {0.4f, -0.35f}, new JointDofModel(new Transform(), mixed()).extractSeed(
                    new Transform(), pose.readCorrection(rig.links().get(0), new Transform()), null), 3e-5f);
        }
    }

    @Test void translationProjectionClampsWithoutPeriodicBranchesAndLockedAxesAddNoVariables() {
        var joints = List.of(mixed());
        var rig = rig(1);
        var kinematics = DlsChainKinematics.capture(bind(rig, joints, settings(joints, 20, 0.1f, 0.1f)).chains().get(0),
                new RuntimeIkFixtures.TestPose(rig.skeleton()));
        for (float[] pair : new float[][] {{-100f, -0.8f}, {-0.8f, -0.8f}, {0f, 0f}, {0.9f, 0.9f}, {100f, 0.9f}}) {
            assertArrayEquals(new float[] {0.2f, pair[1]}, kinematics.project(
                    new float[] {0.2f, pair[0]}, new float[] {0f, 200f}), 0f);
        }
        var lockedTranslation = joint("j1", new RotationDofLimits(LOCKED, LOCKED, LIMITED),
                new TranslationDofLimits(LOCKED, LOCKED, LOCKED));
        assertEquals(0, lockedTranslation.resolveDof().translationCount());
        assertEquals(1, lockedTranslation.resolveDof().activeCount());
        assertNull(DlsSolverProvider.validate(DlsFixtures.asset(List.of(lockedTranslation),
                settings(List.of(lockedTranslation), 20, 0.1f, 0.1f), DlsFixtures.NONZERO_OFFSET).chains().get(0)));
        bind(rig, List.of(lockedTranslation), settings(List.of(lockedTranslation), 20, 0.1f, 0.1f));
    }

    @Test void freeTranslationIsUnsupportedAndCalikoCannotConsumeBoundedTranslation() {
        var free = joint("j1", null, new TranslationDofLimits(FREE, LOCKED, LOCKED));
        var rig = rig(1);
        var result = IkRigBinder.bind(DlsFixtures.asset(List.of(free), settings(List.of(free), 20, 0.1f, 0.1f),
                DlsFixtures.NONZERO_OFFSET), rig.skeleton(), rig.bindings());
        assertFalse(result.isSuccess());
        assertEquals(IkDiagnostic.Code.UNSUPPORTED, result.diagnostics().get(0).code());
        assertTrue(result.diagnostics().get(0).message().contains("FREE translation"));
        var chain = DlsFixtures.asset(List.of(slide()), settings(List.of(slide()), 20, 0.1f, 0.1f),
                DlsFixtures.NONZERO_OFFSET).chains().get(0);
        assertTrue(IkCapabilityRequirements.forChain(chain).contains(IkCapability.TRANSLATION));
        assertFalse(IkSolverRegistry.defaults().capabilitiesOf("lattice:caliko").orElseThrow().contains(IkCapability.TRANSLATION));
    }

    @Test void jacobiansMatchIndependentFiniteDifferencesAndTranslationNeverChangesOrientation() {
        var joints = List.of(mixed(), DlsFixtures.sixJoints().get(1));
        var rig = rig(2);
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var kinematics = DlsChainKinematics.capture(bind(rig, joints, settings(joints, 200, 0.1f, 0.1f)).chains().get(0), pose);
        float[] q = {0.3f, -0.4f, 0.25f};
        float[] jp = kinematics.positionJacobian(q), jr = kinematics.orientationJacobian(q);
        assertEquals(0f, kinematics.effectorPosition(q, new Vector3f()).distance(goal(joints, q).position()), 2e-6f);
        for (int i = 0; i < q.length; i++) {
            float[] plus = q.clone(), minus = q.clone();
            plus[i] += 0.001f; minus[i] -= 0.001f;
            IkPose a = goal(joints, plus), b = goal(joints, minus);
            Vector3f dp = a.position().sub(b.position()).div(0.002f);
            Vector3f dr = IkSo3.rotationVector(a.orientation(), b.orientation(), new Vector3f()).div(0.002f);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(dp.get(axis), jp[axis * q.length + i], 0.001f);
                assertEquals(dr.get(axis), jr[axis * q.length + i], 0.001f);
                if (i == 1) { assertEquals(0f, jr[axis * q.length + i], 0f); }
            }
        }
        assertEquals(0f, IkSo3.rotationVector(kinematics.effectorRotation(q, new Quaternionf()),
                kinematics.effectorRotation(new float[] {q[0], 0.8f, q[2]}, new Quaternionf()), new Vector3f()).length(), 0f);
    }

    @Test void snapshotAndKeepLastValidPreserveTranslationWithAuthoredBaseAndScale() {
        var joints = List.of(mixed(), DlsFixtures.sixJoints().get(1));
        var rig = rig(2);
        var bound = bind(rig, joints, settings(joints, 200, 0.15f, 0.1f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        Transform base = new Transform().translate(0.12f, -0.08f, 0.16f)
                .mul(new Quaternionf().rotationXYZ(0.2f, -0.1f, 0.3f)).scale(1.4f, 1.4f, 1.4f);
        pose.setBaseLocal(rig.links().get(0), base);
        // Build a literal goal with authored translation/scale retained and BIND rotation restored.
        Matrix4f matrix = new Matrix4f().translation(base.getPosition().add(FRAME.transform(new Vector3f(-0.35f, 0, 0))))
                .rotate(FRAME).rotateZ(0.4f).rotate(new Quaternionf(FRAME).conjugate()).scale(1.4f)
                .translate(DlsFixtures.SIX_HINGES.get(1).offset()).rotateY(0.25f)
                .translate(DlsFixtures.TIP_OFFSET).translate(DlsFixtures.NONZERO_OFFSET.position());
        IkPose goal = new IkPose(matrix.getTranslation(new Vector3f()), matrix.getUnnormalizedRotation(new Quaternionf()).normalize());
        IkRuntimeSnapshot snapshot;
        Transform committed;
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(goal));
            var result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            snapshot = runtime.snapshot();
            committed = pose.readCorrection(rig.links().get(0), new Transform());
            assertTrue(committed.getPosition().length() > 0.1f);
            assertEquals(base, pose.readBaseLocal(rig.links().get(0), new Transform()));
            runtime.setChainTarget("arm", DlsFixtures.fullPose(new IkPose(new Vector3f(30, 40, 50), new Quaternionf())));
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS, runtime.evaluate(pose).result("arm").orElseThrow().poseDisposition());
            assertTrue(committed.transform().equals(pose.readCorrection(rig.links().get(0), new Transform()).transform(), 2e-5f));
        }
        var fresh = new RuntimeIkFixtures.TestPose(rig.skeleton());
        fresh.setBaseLocal(rig.links().get(0), base);
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            var restored = runtime.restore(snapshot, fresh).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, restored.status(), restored.toString());
            assertTrue(committed.transform().equals(fresh.readCorrection(rig.links().get(0), new Transform()).transform(), 2e-5f));
            var noTarget = new IkRuntimeSnapshot(1, Map.of(), Map.of(), snapshot.chainEnabled(), snapshot.lastCommittedCorrections());
            assertEquals(IkSolveStatus.NO_TARGET, runtime.restore(noTarget, fresh).result("arm").orElseThrow().status());
            assertEquals(0f, committed.getPosition().distance(runtime.snapshot().lastCommittedCorrections().get("j1").position()), 2e-5f);
        }
    }

    @Test void sixDofVariableOrderAndLimitsUseTheTotalCount() {
        var all = joint("j1", new RotationDofLimits(LIMITED, LIMITED, LIMITED),
                new TranslationDofLimits(LIMITED, LIMITED, LIMITED));
        var dof = all.resolveDof();
        assertEquals(6, dof.activeCount());
        for (int i = 0; i < 6; i++) { assertEquals(i % 3, dof.axes().get(i).frameAxis()); }
        var chain = DlsFixtures.asset(List.of(all), settings(List.of(all), 20, 0.1f, 0.1f), DlsFixtures.NONZERO_OFFSET).chains().get(0);
        assertNull(DlsSolverProvider.validate(chain));
        var wrong = new ChainDefinition(chain.id(), chain.root(), chain.links(), chain.effectorRole(), chain.effectorOffset(),
                null, chain.targetId(), DlsFixtures.defaultDls(), null, null);
        // Default six-hinge settings have six scales, valid for one generic six-variable joint.
        assertNull(DlsSolverProvider.validate(wrong));
        var mixed = List.of(mixed());
        var wrongLength = DlsFixtures.asset(mixed, DlsFixtures.defaultDls(), DlsFixtures.NONZERO_OFFSET).chains().get(0);
        assertTrue(DlsSolverProvider.validate(wrongLength).contains("compiled DOF count"));
        List<JointDefinition> tooMany = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tooMany.add(joint("j" + (i + 1), all.dof().rotation(), all.dof().translation()));
        }
        assertTrue(DlsSolverProvider.validate(DlsFixtures.asset(tooMany, settings(tooMany, 20, 0.1f, 0.1f),
                DlsFixtures.NONZERO_OFFSET).chains().get(0)).contains("at most 32 compiled DOF, chain has 36"));
    }

    @Test void independentChannelStepCapsDoNotFreezeTranslationWhenRotationIsLockedByTheStepLimit() {
        var joints = List.of(mixed());
        var rig = rig(1);
        var chain = bind(rig, joints, settings(joints, 1, 0f, 0.03f)).chains().get(0);
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (var solver = new DlsSolverProvider().create(chain)) {
            var attempt = solver.solve(new IkSolveRequest(chain, DlsFixtures.positionOnly(goal(joints,
                    new float[] {0f, 0.7f})), chain.definition().solver(), 4096), pose, pose);
            assertEquals(1, attempt.iterationsUsed());
            float[] q = new JointDofModel(new Transform(), mixed()).extractSeed(new Transform(),
                    pose.readCorrection(rig.links().get(0), new Transform()), null);
            assertEquals(0f, q[0], 1e-6f);
            assertEquals(0.03f, q[1], 1e-6f);
        }
        var sphere = joint("j1", new RotationDofLimits(LIMITED, LIMITED, LIMITED),
                new TranslationDofLimits(LIMITED, LIMITED, LIMITED));
        chain = bind(rig, List.of(sphere), settings(List.of(sphere), 1, 0.12f, 0.025f)).chains().get(0);
        pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        try (var solver = new DlsSolverProvider().create(chain)) {
            solver.solve(new IkSolveRequest(chain, DlsFixtures.fullPose(goal(List.of(sphere),
                    new float[] {0.7f, 0.6f, 0.5f, 0.7f, 0.6f, 0.5f})), chain.definition().solver(), 4096), pose, pose);
            float[] q = new JointDofModel(new Transform(), sphere).extractSeed(new Transform(),
                    pose.readCorrection(rig.links().get(0), new Transform()), null);
            assertTrue(new Vector3f(q[0], q[1], q[2]).length() <= 0.120001f);
            assertTrue(new Vector3f(q[3], q[4], q[5]).length() <= 0.025001f);
            assertTrue(new Vector3f(q[3], q[4], q[5]).length() > 0f);
        }
    }

    @Test void orientationOnlySolveChangesRotationAndPreservesTranslationSeed() {
        var joints = List.of(mixed());
        var rig = rig(1);
        var bound = bind(rig, joints, settings(joints, 100, 0.1f, 0.1f));
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var model = new JointDofModel(new Transform(), mixed());
        pose.setCorrection(rig.links().get(0), model.correction(new Transform(), new float[] {0f, 0.2f}, 0));
        pose.refreshFrom(rig.links().get(0));
        try (var runtime = IkRuntime.create(bound, IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.orientationOnly(goal(joints, new float[] {0.4f, 0.8f})));
            var result = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertArrayEquals(new float[] {0.4f, 0.2f}, model.extractSeed(new Transform(),
                    pose.readCorrection(rig.links().get(0), new Transform()), null), 3e-5f);
        }
    }

    @Test void nonIdentityBindAndAuthoredScaleUseBlockOffsetsWithoutRotatingTranslationWithTheJoint() {
        Quaternionf bindRotation = new Quaternionf().rotationXYZ(0.3f, 0.2f, -0.1f);
        Transform bind = new Transform().translate(1, 2, 3).mul(bindRotation).scale(1.8f, 1.8f, 1.8f);
        Transform base = new Transform().translate(4, 5, 6).mul(new Quaternionf().rotationXYZ(-0.2f, 0.1f, 0.4f))
                .scale(2.2f, 2.2f, 2.2f);
        var model = new JointDofModel(bind, mixed());
        float[] values = {0.4f, -0.35f};
        Transform correction = model.correction(base, values, 0);
        Transform local = base.copy().mul(correction);
        Vector3f expected = base.getPosition().add(bindRotation.transform(FRAME.transform(new Vector3f(-0.35f, 0, 0))));
        assertEquals(0f, expected.distance(local.getPosition()), 2e-6f);
        Quaternionf rotation = new Quaternionf(bindRotation).mul(FRAME).rotateZ(0.4f).mul(new Quaternionf(FRAME).conjugate());
        assertEquals(0f, IkSo3.rotationVector(rotation, local.getRotation(), new Vector3f()).length(), 1e-6f);
        assertArrayEquals(values, model.extractSeed(base, correction, null), 2e-6f);
        assertEquals(0f, local.getPosition().distance(base.copy().mul(model.correction(base, new float[] {-0.5f, -0.35f}, 0))
                .getPosition()), 2e-6f);
        assertTrue(model.isLegalCorrection(base, correction, null));
        assertFalse(model.isLegalCorrection(base, correction.copy().translateWorld(new Vector3f(0.5f, 0.6f, 0.7f)), null));
        var pureSlide = new JointDofModel(bind, slide());
        assertFalse(pureSlide.isLegalCorrection(base, pureSlide.correction(base, new float[] {0.3f}, 0)
                .mul(new Quaternionf().rotateX(0.1f)), null));
    }

    @Test void prismaticFrameAxisRulesAreSymmetricWithHingeAndChannelsValidateIndependently() {
        var translation = new TranslationDofLimits(LIMITED, LOCKED, LOCKED);
        for (float sign : new float[] {-1f, 1f}) {
            var joint = new JointDefinition("j1", JointType.PRISMATIC, null, FRAME, new Vector3f(sign, 0, 0), null,
                    0, 0, null, null, 0, null, null, new JointDofLimits(new RotationDofLimits(FREE, FREE, FREE), translation));
            assertEquals(4, joint.resolveDof().activeCount());
            assertEquals(3, joint.resolveDof().rotationCount());
            assertEquals(1, joint.resolveDof().translationCount());
            assertEquals(FRAME.transform(new Vector3f(1, 0, 0)), joint.resolveDof().translationAxes().get(0).boneLocalAxis());
        }
        for (Vector3f axis : List.of(new Vector3f(0, 1, 0), new Vector3f(0.6f, 0, 0.8f))) {
            assertThrows(IllegalArgumentException.class, () -> new JointDefinition("j1", JointType.PRISMATIC, null, FRAME,
                    axis, null, 0, 0, null, null, 0, null, null, new JointDofLimits(null, translation)));
        }
        assertThrows(IllegalArgumentException.class, () -> new JointDefinition("j1", JointType.PRISMATIC, null, FRAME,
                new Vector3f(1, 0, 0), null, 0, 0, null, null, 0, null, null,
                new JointDofLimits(null, new TranslationDofLimits(LIMITED, LIMITED, LOCKED))));
        var skew = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES.subList(0, 1), new Matrix4f().scale(1, 2, 1));
        var result = IkRigBinder.bind(DlsFixtures.asset(List.of(slide()), settings(List.of(slide()), 20, 0.1f, 0.1f),
                DlsFixtures.NONZERO_OFFSET), skew.skeleton(), skew.bindings());
        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().get(0).message().contains("uniform"));
    }
}
