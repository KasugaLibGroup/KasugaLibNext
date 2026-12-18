package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

class IkRigBinderHingeFrameTest {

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
            public IkSolver create(BoundIkChain chain) {
                throw new UnsupportedOperationException("not used by binder tests");
            }
        });
    }

    private static ChainDefinition chainWithJoint(JointDefinition secondLink) {
        SolverSettings solver = new SolverSettings("test:hinge", 0.000625f, 0.0017453293f, 0.7853982f,
                256, 8, 16, 0, 0f, 0f, 0f, new float[0], "");
        return IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), secondLink), "tip", null, null,
                "goalTarget", solver);
    }

    private static JointDefinition hinge(String role) {
        return new JointDefinition(role, JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                (float) -Math.PI / 2f, (float) Math.PI / 2f, null, null, 0f, null, null);
    }

    private static IkBindResult bind(IkBindFixtures.Rig rig, ChainDefinition chain,
            IkSolverRegistry registry) {
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, chain,
                IkBindFixtures.bonePosition("goalTarget", "goal"));
        return IkRigBinder.bind(asset, rig.skeleton(), rig.bindings(),
                IkBindOptions.defaults(), registry);
    }

    @Test
    void rejectsHingeWhenSkeletonTransformIsNonUniform() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        rig.skeleton().setTransform(new Transform().scale(2f, 1f, 1f));

        assertFailure(bind(rig, chainWithJoint(hinge("arm")), hingeRegistry()),
                IkDiagnostic.Code.UNSUPPORTED);
    }

    @Test
    void rejectsHingeWhenAnAncestorLocalIsShearedOrReflected() {
        Transform shear = new Transform();
        shear.transform().m01(0.25f);
        Transform reflection = new Transform().scale(-1f, 1f, 1f);
        for (Transform ancestor : new Transform[] { shear, reflection }) {
            IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
            rig.base().setTransform(ancestor);
            assertFailure(bind(rig, chainWithJoint(hinge("arm")), hingeRegistry()),
                    IkDiagnostic.Code.UNSUPPORTED);
        }
    }

    @Test
    void freeAndLegacyEulerStillBindUnderTheSameNonUniformFrame() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        rig.skeleton().setTransform(new Transform().scale(2f, 1f, 1f));
        ChainDefinition free = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");
        IkBindResult result = bind(rig, free, IkSolverRegistry.defaults());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));

        IkBindFixtures.Rig legacyRig = IkBindFixtures.basicRig();
        legacyRig.skeleton().setTransform(new Transform().scale(2f, 1f, 1f));
        ChainDefinition legacy = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.legacyEuler("arm")), "tip",
                "goalTarget");
        IkBindResult legacyResult = bind(legacyRig, legacy, IkSolverRegistry.defaults());
        assertTrue(legacyResult.isSuccess(), () -> String.valueOf(legacyResult.diagnostics()));
    }
}
