package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRigBinderCapabilityTest {

    private static IkBindResult bind(ChainDefinition chain, TargetDefinition target) {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, chain, target);
        return IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());
    }

    private static IkSolverRegistry hingeRegistry() {
        return IkSolverRegistry.empty().with(new IkSolverProvider() {
            @Override
            public String id() {
                return "test:hinge";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION, IkCapability.HINGE,
                        IkCapability.BIND_REFERENCE);
            }

            @Override
            public cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver create(
                    cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain chain) {
                throw new UnsupportedOperationException("not used by binder tests");
            }
        });
    }

    private static IkBindResult bindWithRegistry(ChainDefinition chain, TargetDefinition target,
            IkSolverRegistry registry, IkBindFixtures.Rig rig) {
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, chain, target);
        return IkRigBinder.bind(asset, rig.skeleton(), rig.bindings(),
                cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions.defaults(), registry);
    }

    private static JointDefinition hingeReference(String role, JointReference reference) {
        return new JointDefinition(role, cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType.HINGE,
                reference, null, new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                (float) -Math.PI / 2f, (float) Math.PI / 2f, null, null, 0f, null, null);
    }

    @Test
    void acceptsHingeWithBindReferenceForACapableProvider() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition chain = chainWithJoint(hingeReference("arm", JointReference.BIND), "test:hinge");
        IkBindResult result = bindWithRegistry(chain, IkBindFixtures.bonePosition("goalTarget", "goal"),
                hingeRegistry(), rig);

        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void defaultCalikoStillRejectsHingeThroughCapabilities() {
        ChainDefinition chain = chainWithJoint(hingeReference("arm", JointReference.BIND));
        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsHingeWithInputReferenceEvenForACapableProvider() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition chain = chainWithJoint(hingeReference("arm", JointReference.INPUT), "test:hinge");
        assertFailure(bindWithRegistry(chain, IkBindFixtures.bonePosition("goalTarget", "goal"),
                hingeRegistry(), rig), IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsHingeWhoseBindGeometryIsNotPositiveUniformAffine() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        rig.arm().setTransform(new Transform().translate(0f, 1f, 0f).scale(2f, 1f, 1f));
        ChainDefinition chain = chainWithJoint(hingeReference("arm", JointReference.BIND), "test:hinge");

        assertFailure(bindWithRegistry(chain, IkBindFixtures.bonePosition("goalTarget", "goal"),
                hingeRegistry(), rig), IkDiagnostic.Code.UNSUPPORTED);
    }

    private static ChainDefinition chainWithJoint(JointDefinition secondLink) {
        return IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), secondLink), "tip", "goalTarget");
    }

    private static ChainDefinition chainWithJoint(JointDefinition secondLink, String algorithm) {
        SolverSettings solver = new SolverSettings(algorithm, 0.000625f, 0.0017453293f, 0.7853982f,
                256, 8, 16, 0, 0f, 0f, 0f, new float[0], "");
        return IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), secondLink), "tip", null, null,
                "goalTarget", solver);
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
        JointDefinition bindReference = new JointDefinition("arm", cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType.FREE_ROTATION,
                JointReference.BIND, null, null, null, 0f, 0f, null, null, 0f, null, null);

        assertFailure(bind(chainWithJoint(bindReference), IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsNonIdentityJointFrame() {
        JointDefinition rotatedFrame = new JointDefinition("arm",
                cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType.FREE_ROTATION, null,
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
        SolverSettings terminal = new SolverSettings("lattice:caliko_terminal", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0f, 0f, 0f, new float[0], "");
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip",
                null, null, "goalTarget", terminal);

        assertFailure(bind(chain, IkBindFixtures.bonePosition("goalTarget", "goal")),
                IkDiagnostic.Code.UNSUPPORTED);
    }
}
