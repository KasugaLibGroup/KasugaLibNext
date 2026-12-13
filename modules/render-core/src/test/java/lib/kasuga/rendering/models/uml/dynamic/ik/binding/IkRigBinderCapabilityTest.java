package lib.kasuga.rendering.models.uml.dynamic.ik.binding;

import static lib.kasuga.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import lib.kasuga.rendering.models.uml.dynamic.ik.ChainDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointReference;
import lib.kasuga.rendering.models.uml.dynamic.ik.SolverSettings;
import lib.kasuga.rendering.models.uml.dynamic.ik.TargetDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

class IkRigBinderCapabilityTest {

    private static IkBindResult bind(ChainDefinition chain, TargetDefinition target) {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, chain, target);
        return IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());
    }

    private static ChainDefinition chainWithJoint(JointDefinition secondLink) {
        return IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), secondLink), "tip", "goalTarget");
    }

    @Test
    void acceptsFreeRotationAndLegacyEuler() {
        ChainDefinition chain = chainWithJoint(IkBindFixtures.legacyEuler("arm"));
        IkBindResult result = bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal"));

        assertTrue(result.isSuccess());
    }

    @Test
    void acceptsPoseModeWithoutActiveOrientation() {
        IkBindResult result = bind(IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.bonePoseWithoutOrientation("goalTarget", "goal"));

        assertTrue(result.isSuccess());
    }

    @Test
    void rejectsPoseTargetWithActiveOrientation() {
        assertFailure(bind(IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.bonePose("goalTarget", "goal")), IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsLegacyDirectionTarget() {
        assertFailure(bind(IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.boneLegacyDirection("goalTarget", "goal")), IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsPartialPositionMask() {
        assertFailure(bind(IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.partialPosition("goalTarget", "goal")), IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsActiveOrientationOnPositionMode() {
        assertFailure(bind(IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.orientationOnly("goalTarget", "goal")), IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsNonIdentityEffectorOffset() {
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                IkBindFixtures.offsetPose(0.1f), null, "goalTarget", null);

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsTerminalJoint() {
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                null, IkBindFixtures.free("tip"), "goalTarget", null);

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsJointTypesOutsideStagedSupport() {
        List<JointDefinition> unsupported = List.of(
                IkBindFixtures.fixed("arm"),
                IkBindFixtures.hinge("arm"),
                IkBindFixtures.legacyHinge("arm"),
                IkBindFixtures.legacyRotor("arm"),
                IkBindFixtures.rotor("arm"),
                IkBindFixtures.swingTwist("arm"),
                IkBindFixtures.prismatic("arm"));

        for (JointDefinition joint : unsupported) {
            assertFailure(bind(chainWithJoint(joint), IkBindFixtures.bonePosition("goalTarget", "goal")),
                    IkDiagnostic.Code.UNSUPPORTED);
        }
    }

    @Test
    void rejectsBindReference() {
        JointDefinition bindReference = new JointDefinition("arm", lib.kasuga.rendering.models.uml.dynamic.ik.JointType.FREE_ROTATION,
                JointReference.BIND, null, null, null, 0f, 0f, null, null, 0f, null, null);

        assertFailure(bind(chainWithJoint(bindReference), IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsNonIdentityJointFrame() {
        JointDefinition rotatedFrame = new JointDefinition("arm",
                lib.kasuga.rendering.models.uml.dynamic.ik.JointType.FREE_ROTATION, null,
                new Quaternionf().rotateY(0.4f), null, null, 0f, 0f, null, null, 0f, null, null);

        assertFailure(bind(chainWithJoint(rotatedFrame), IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsDlsAlgorithm() {
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                null, null, "goalTarget", IkBindFixtures.dls());

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsUnknownAlgorithm() {
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                null, null, "goalTarget", IkBindFixtures.unknownAlgorithm());

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsCalikoTerminalAlgorithm() {
        SolverSettings terminal = new SolverSettings("kasuga:caliko_terminal", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0f, 0f, 0f, new float[0], "");
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                null, null, "goalTarget", terminal);

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }
}
