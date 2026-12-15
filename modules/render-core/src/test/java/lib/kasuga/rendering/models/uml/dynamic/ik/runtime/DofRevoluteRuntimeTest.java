package lib.kasuga.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import lib.kasuga.rendering.models.uml.dynamic.ik.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.*;
import lib.kasuga.rendering.models.uml.math.Transform;

/** Exercises generic REVOLUTE admission, writeback, history and unsupported-channel gates. */
class DofRevoluteRuntimeTest {
    private static final DofAxisLimit LOCKED = new DofAxisLimit(DofState.LOCKED, 0f, 0f);
    private static final DofAxisLimit FREE = new DofAxisLimit(DofState.FREE, 0f, 0f);
    private static final DofAxisLimit LIMITED = new DofAxisLimit(DofState.LIMITED, -1.5f, 1.5f);

    private static JointDefinition explicit(JointType type, RotationDofLimits rotation,
            TranslationDofLimits translation, boolean negative) {
        return new JointDefinition("j1", type, null, new Quaternionf(),
                type == JointType.HINGE ? new Vector3f(0, 0, negative ? -1 : 1) : null,
                type == JointType.HINGE ? new Vector3f(1, 0, 0) : null,
                0f, 0f, null, null, 0f, null, null, new JointDofLimits(rotation, translation));
    }

    private static IkAssetDefinition asset(JointDefinition first) {
        List<JointDefinition> joints = new ArrayList<>(DlsFixtures.sixJoints());
        joints.set(0, first);
        int n = joints.stream().mapToInt(joint -> joint.resolveDof().activeCount()).sum();
        var defaults = DlsFixtures.defaultDls();
        var settings = DlsFixtures.dlsSettings(defaults.positionTolerance(), defaults.orientationTolerance(),
                defaults.maxRotationStep(), defaults.totalStepBudget(), defaults.iterations(), defaults.damping(),
                defaults.maxTranslationStep(), defaults.characteristicLength(), DlsFixtures.unitScales(n),
                defaults.seedStrategy());
        return DlsFixtures.asset(joints, settings, DlsFixtures.NONZERO_OFFSET);
    }

    @Test void oneRotationAxisOnEveryPresetRunsAndPreservesTheHingePoseBits() {
        float[][] expected = solve(DlsFixtures.defaultAsset());
        for (JointType type : JointType.values()) {
            for (boolean negative : type == JointType.HINGE ? new boolean[] {false, true} : new boolean[] {false}) {
                var first = explicit(type, new RotationDofLimits(LOCKED, LOCKED, LIMITED), null, negative);
                assertEquals(DofKind.REVOLUTE, first.resolveDof().kind());
                assertEquals(1, first.resolveDof().activeCount());
                float[][] actual = solve(asset(first));
                for (int index = 0; index < actual.length; index++) {
                    assertArrayEquals(expected[index], actual[index], 0f, type + " joint " + index);
                }
            }
        }
    }

    private static float[][] solve(IkAssetDefinition definition) {
        var rig = DlsFixtures.sixRig();
        var bound = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), bound.diagnostics().toString());
        var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        var kinematics = DlsChainKinematics.capture(bound.rig().orElseThrow().chains().get(0), pose);
        assertEquals(6, kinematics.dofCount());
        assertEquals(6, kinematics.jointCount());
        float[][] result = new float[6][];
        try (var runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
            runtime.setChainTarget("arm", DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES)));
            var evaluation = runtime.evaluate(pose).result("arm").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, evaluation.status(), evaluation.toString());
            var saved = runtime.snapshot();
            for (int index = 0; index < 6; index++) {
                result[index] = pose.readCorrection(rig.links().get(index), new Transform()).transform().get(new float[16]);
            }
            runtime.restore(saved, pose);
            assertEquals(IkSolveStatus.SATISFIED, runtime.evaluate(pose).result("arm").orElseThrow().status());
        }
        return result;
    }

    @Test void singleFreeAxisUsesUnboundedSingleAxisMathIncludingYBeyondNinetyDegrees() {
        JointDefinition joint = explicit(JointType.FREE_ROTATION, new RotationDofLimits(LOCKED, FREE, LOCKED), null, false);
        HingeJointModel model = HingeJointModel.from(new Transform(), joint);
        float q = (float) Math.toRadians(120);
        assertEquals(q, model.projectAngle(q, q), 0f);
        assertEquals(q, model.projectRotation(model.localRotation(q), q), 1e-6f);
        assertTrue(model.isLegalLocalRotation(model.localRotation(q), q));
        assertEquals(8f, model.projectAngle(8f, 8f), 0f);
        assertTrue(model.isLegalLocalRotation(model.localRotation(8f), 8f));
        HingeJointModel limited = HingeJointModel.from(new Transform(),
                explicit(JointType.HINGE, new RotationDofLimits(LOCKED, LOCKED, LIMITED), null, false));
        assertEquals(1.5f, limited.projectAngle(2f, 0f), 0f);
    }

    @Test void sphericalLockedAndTranslationChannelsAreRejectedAtBindAndRuntimeCreation() {
        var single = new RotationDofLimits(LOCKED, LOCKED, LIMITED);
        for (JointDefinition first : List.of(
                explicit(JointType.FREE_ROTATION, new RotationDofLimits(FREE, FREE, LOCKED), null, false),
                explicit(JointType.FREE_ROTATION, new RotationDofLimits(LOCKED, LOCKED, LOCKED), null, false),
                explicit(JointType.HINGE, new RotationDofLimits(LOCKED, LOCKED, LOCKED), null, false),
                explicit(JointType.FREE_ROTATION, single, new TranslationDofLimits(LOCKED, LOCKED, LOCKED), false))) {
            var definition = asset(first);
            var rig = DlsFixtures.sixRig();
            var result = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
            assertFalse(result.isSuccess());
            assertEquals(IkDiagnostic.Code.UNSUPPORTED, result.diagnostics().get(0).code());
            String message = result.diagnostics().get(0).message();
            assertTrue(first.dof().translation() != null ? message.contains("translation")
                    : message.contains("joint type " + first.resolveDof().kind()) && message.contains("not validated"), message);
            var chain = new BoundIkChain(definition.chains().get(0), "arm", rig.links().get(0), rig.links(), rig.tip(), null);
            var bypass = new BoundIkRig(definition, rig.skeleton(), rig.bindings(), List.of(chain));
            assertThrows(UnsupportedOperationException.class, () -> IkRuntime.create(bypass, IkSolverRegistry.defaults()));
        }
    }

    @Test void explicitDofCannotReachCalikoAndTriggersGeometryChecksOnOtherPresets() {
        var first = explicit(JointType.FREE_ROTATION, new RotationDofLimits(LOCKED, LOCKED, LIMITED), null, false);
        var definition = asset(first);
        var joints = definition.chains().get(0).links();
        var caliko = DlsFixtures.asset(joints, SolverSettings.calikoDefaults(), DlsFixtures.NONZERO_OFFSET);
        var rig = DlsFixtures.sixRig();
        var rejected = IkRigBinder.bind(caliko, rig.skeleton(), rig.bindings());
        assertFalse(rejected.isSuccess());
        assertTrue(rejected.diagnostics().get(0).message().contains("PER_AXIS_DOF"));
        var skewed = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, new org.joml.Matrix4f().scale(1f, 2f, 1f));
        rejected = IkRigBinder.bind(definition, skewed.skeleton(), skewed.bindings());
        assertFalse(rejected.isSuccess());
        assertEquals(IkDiagnostic.Code.UNSUPPORTED, rejected.diagnostics().get(0).code());
        assertTrue(rejected.diagnostics().get(0).message().contains("uniform"));
    }

    @Test void providerCountsCompiledDofAndRejectsMismatchedScalesWithoutBinder() {
        List<JointDefinition> joints = new ArrayList<>();
        for (int index = 0; index <= DlsSolverProvider.MAX_DOF; index++) {
            joints.add(new JointDefinition("j" + index, JointType.HINGE, null, null,
                    new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), -1f, 1f, null, null, 0f, null, null));
        }
        var settings = DlsFixtures.defaultDls();
        var tooMany = new ChainDefinition("large", "j0", joints, "tip", null, null, "goalTarget", settings, null, null);
        assertTrue(DlsSolverProvider.validate(tooMany).contains("at most 32"));
        var sphere = asset(explicit(JointType.FREE_ROTATION, new RotationDofLimits(FREE, FREE, LOCKED), null, false));
        assertTrue(DlsSolverProvider.validate(sphere.chains().get(0)).contains("SPHERICAL"));
        var first = explicit(JointType.HINGE, new RotationDofLimits(LOCKED, LOCKED, LIMITED), null, false);
        var definition = asset(first);
        var mismatched = new ChainDefinition("arm", "j1", definition.chains().get(0).links(), "tip", null, null,
                "goalTarget", DlsFixtures.dlsSettings(1e-5f, 1e-5f, 1f, 100, 10, 0.1f, 1f, 1f, new float[] {1f}, "current"), null, null);
        assertTrue(DlsSolverProvider.validate(mismatched).contains("compiled DOF count"));
    }
}
