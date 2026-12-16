package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

class IkRigBinderRoleTest {

    @Test
    void bindsValidDefinitionAndExposesResolvedIdentity() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.basicAsset();

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess());
        BoundIkRig bound = result.rig().orElseThrow();
        assertSame(asset, bound.definition());
        assertSame(rig.skeleton(), bound.skeleton());
        assertEquals(IkBindFixtures.BASIC_ROLES, bound.definition().roles());
        assertEquals(4, bound.roleBindings().size());

        BoundIkChain chain = bound.chains().get(0);
        assertEquals("support", chain.id());
        assertSame(chain.definition(), asset.chains().get(0));
        assertSame(rig.base(), chain.root());
        assertEquals(List.of(rig.base(), rig.arm()), chain.links());
        assertSame(rig.tip(), chain.effector());
        assertSame(rig.goal(), chain.targetSource().orElseThrow());
        assertTrue(chain.hasTargetSource());
        assertTrue(bound.chain("support").isPresent());
        assertTrue(bound.chain("missing").isEmpty());
    }

    @Test
    void rejectsMissingRoleBinding() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.remove("goal");

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);
    }

    @Test
    void rejectsExtraRoleBinding() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put("ghost", rig.rig());

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);
    }

    @Test
    void reportsMissingAndExtraRolesTogether() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.remove("goal");
        bindings.put("ghost", rig.rig());

        IkBindResult result = IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings);

        assertFalse(result.isSuccess());
        assertEquals(2, result.diagnostics().size());
        assertEquals(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, result.diagnostics().get(0).code());
        assertEquals(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, result.diagnostics().get(1).code());
    }

    @Test
    void rejectsNullRoleKey() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put(null, rig.rig());

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);
    }

    @Test
    void rejectsNullRoleValue() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put("goal", null);

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);
    }

    @Test
    void rejectsTwoRolesMappingToSameBone() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put("arm", rig.base());

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);
    }

    @Test
    void rejectsForeignBoneWithSameNameAndIndex() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Bone foreign = new Bone("base", new cn.kycraft.lattice.rendering.models.uml.math.Transform(), null);
        foreign.setIndex(rig.base().getIndex());
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put("base", foreign);

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), bindings),
                IkDiagnostic.Code.FOREIGN_BONE);
    }

    @Test
    void rejectsNullInputsAsInvalidValue() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.basicAsset();

        assertFailure(IkRigBinder.bind(null, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.INVALID_VALUE);
        assertFailure(IkRigBinder.bind(asset, null, rig.bindings()),
                IkDiagnostic.Code.INVALID_VALUE);
        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), null),
                IkDiagnostic.Code.INVALID_VALUE);
        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings(), null),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    static void assertFailure(IkBindResult result, IkDiagnostic.Code expected) {
        IkBindAssertions.assertFailure(result, expected);
    }
}
