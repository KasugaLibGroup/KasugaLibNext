package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.DlsSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

/**
 * Binder/provider validation for the lattice:dls branch. Unsupported settings must be rejected at
 * bind or create instead of being silently ignored.
 */
class DlsValidationTest {

    @Test
    void defaultsRegistryExposesDlsAsACoupledPositionAndPoseProvider() {
        IkSolverRegistry registry = IkSolverRegistry.defaults();
        assertTrue(registry.find(DlsSolverProvider.ID).isPresent());
        var capabilities = registry.capabilitiesOf(DlsSolverProvider.ID).orElseThrow();
        assertTrue(capabilities.containsAll(java.util.Set.of(
                IkCapability.POSITION, IkCapability.COUPLED_POSE, IkCapability.HINGE,
                IkCapability.BIND_REFERENCE, IkCapability.JOINT_FRAME,
                IkCapability.PARTIAL_POSITION_MASK, IkCapability.EFFECTOR_OFFSET)));
        assertTrue(capabilities.contains(IkCapability.FREE_ROTATION));
        assertTrue(capabilities.contains(IkCapability.SPHERICAL));
        assertFalse(capabilities.contains(IkCapability.LEGACY_EULER));
        assertFalse(capabilities.contains(IkCapability.TERMINAL_JOINT));
    }

    @Test
    void unknownSeedStrategyIsRejectedAtBind() {
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 80, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(6), "guess");
        IkBindResult result = bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET));
        assertFalse(result.isSuccess());
        assertTrue(mentions(result, "seed strategy"), diagnostics(result));
    }

    @Test
    void variableScalesCountMustEqualHingeCount() {
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 80, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(5), "current");
        IkBindResult result = bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                DlsFixtures.NONZERO_OFFSET));
        assertFalse(result.isSuccess());
        assertTrue(mentions(result, "variableScales count"), diagnostics(result));
    }

    @Test
    void providerRejectsSettingsThatBypassTheBinder() {
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 80, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(5), "current");
        ChainDefinition chain = new ChainDefinition("arm", "j1", DlsFixtures.sixJoints(), "tip",
                DlsFixtures.NONZERO_OFFSET, null, "goalTarget", settings, null, null);
        var bone = unusedBone();
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new DlsSolverProvider().create(new BoundIkChain(chain, "arm", bone, List.of(bone),
                        bone, java.util.Optional.empty())));
        assertTrue(failure.getMessage().contains("variableScales count"), failure.getMessage());
        assertFalse(DlsSolverProvider.supportsSeed("guess"));
        assertTrue(DlsSolverProvider.SEED_STRATEGIES.contains("previous"));
        assertTrue(DlsSolverProvider.SEED_STRATEGIES.contains("current"));
        assertTrue(DlsSolverProvider.SEED_STRATEGIES.contains("bind"));
    }

    @Test
    void freeLinkMixedIntoTheChainIsRejectedByMissingCapability() {
        List<JointDefinition> joints = new ArrayList<>(DlsFixtures.sixJoints());
        joints.set(2, new JointDefinition("j3", JointType.FREE_ROTATION, JointReference.INPUT, null,
                null, null, 0f, 0f, null, null, 0f, null, null));
        IkBindResult result = bind(DlsFixtures.asset(joints, DlsFixtures.defaultDls(),
                DlsFixtures.NONZERO_OFFSET));
        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.code() == IkDiagnostic.Code.UNSUPPORTED));
    }

    @Test
    void terminalJointIsRejected() {
        List<JointDefinition> joints = DlsFixtures.sixJoints();
        JointDefinition terminal = new JointDefinition("tip", JointType.HINGE, JointReference.BIND,
                null, new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f), -1f, 1f, null, null, 0f,
                null, null);
        ChainDefinition chain = new ChainDefinition("arm", "j1", joints, "tip",
                DlsFixtures.NONZERO_OFFSET, terminal, "goalTarget", DlsFixtures.defaultDls(), null, null);
        IkAssetDefinition definition = new IkAssetDefinition(1,
                List.of("j1", "j2", "j3", "j4", "j5", "j6", "tip"), List.of(chain),
                List.of(new TargetDefinition("goalTarget", TargetMode.POSE, SourceKind.EXTERNAL, null,
                        null, null, null, null, null, null)),
                List.of());
        IkBindResult result = bind(definition);
        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.code() == IkDiagnostic.Code.UNSUPPORTED));
    }

    @Test
    void dlsChainCannotJoinADiamondGroup() {
        RuntimeIkFixtures.TwoChainRig rig = RuntimeIkFixtures.diamondRig();
        SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 80, 0.05f, 2f, 1f,
                DlsFixtures.unitScales(2), "current");
        List<JointDefinition> first = List.of(RuntimeIkFixtures.hinge("aBase"),
                RuntimeIkFixtures.hinge("aArm"));
        List<JointDefinition> second = List.of(RuntimeIkFixtures.hinge("bBase"),
                RuntimeIkFixtures.hinge("bArm"));
        ChainDefinition chainA = new ChainDefinition("chainA", "aBase", first, "aTip", null, null,
                "goalA", settings, null, null);
        ChainDefinition chainB = new ChainDefinition("chainB", "bBase", second, "bTip", null, null,
                "goalB", settings, null, null);
        IkAssetDefinition definition = new IkAssetDefinition(1,
                List.of("aBase", "aArm", "aTip", "bBase", "bArm", "bTip"),
                List.of(chainA, chainB),
                List.of(RuntimeIkFixtures.constantTarget("goalA"),
                        RuntimeIkFixtures.constantTarget("goalB")),
                List.of(new DiamondDefinition("closure", "chainA", "chainB", 8, 0.01f)));
        IkBindResult result = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.code() == IkDiagnostic.Code.INVALID_DIAMOND
                        && diagnostic.message().contains("single-chain")),
                String.valueOf(result.diagnostics()));
    }

    @Test
    void dlsSeedDocumentedStrategiesRoundTrip() {
        assertEquals(java.util.Set.of("current", "bind", "previous"),
                DlsSolverProvider.SEED_STRATEGIES);
        for (String seed : DlsSolverProvider.SEED_STRATEGIES) {
            SolverSettings settings = DlsFixtures.dlsSettings(DlsFixtures.POSITION_TOLERANCE,
                    DlsFixtures.ORIENTATION_TOLERANCE, 0.6f, 4096, 80, 0.05f, 2f, 1f,
                    DlsFixtures.unitScales(6), seed);
            assertTrue(bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings,
                    DlsFixtures.NONZERO_OFFSET)).isSuccess(), seed);
        }
    }

    // ------------------------------------------------------------------

    private static IkBindResult bind(IkAssetDefinition definition) {
        DlsFixtures.SixRig rig = DlsFixtures.sixRig();
        return IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
    }

    private static boolean mentions(IkBindResult result, String text) {
        return result.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.message().contains(text));
    }

    private static String diagnostics(IkBindResult result) {
        return String.valueOf(result.diagnostics());
    }

    private static cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone unusedBone() {
        return new cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone("unused",
                new cn.kycraft.lattice.rendering.models.uml.math.Transform(), null);
    }
}
