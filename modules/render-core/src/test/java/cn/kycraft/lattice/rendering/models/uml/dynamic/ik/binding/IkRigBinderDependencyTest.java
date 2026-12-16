package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

class IkRigBinderDependencyTest {

    @Test
    void rejectsTargetSourceThatIsItsOwnDriver() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES,
                IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.bonePosition("goalTarget", "arm"));

        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.TARGET_DEPENDENCY);
    }

    @Test
    void rejectsTargetSourceInDriverSubtree() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES,
                IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.bonePosition("goalTarget", "tip"));

        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.TARGET_DEPENDENCY);
    }

    @Test
    void acceptsAncestorOfDriversAsTargetSource() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.put("rig", rig.rig());
        List<String> roles = List.of("base", "arm", "tip", "goal", "rig");
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(roles,
                IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.bonePosition("goalTarget", "rig"));

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), bindings);

        assertTrue(result.isSuccess());
        assertSame(rig.rig(), result.rig().orElseThrow().chains().get(0).targetSource().orElseThrow());
    }

    @Test
    void acceptsConstantTargetWithoutHierarchyDependency() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        List<String> roles = List.of("base", "arm", "tip");
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.remove("goal");
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(roles, chain,
                IkBindFixtures.constantPosition("goalTarget"));

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), bindings);

        assertTrue(result.isSuccess());
        assertTrue(result.rig().orElseThrow().chains().get(0).targetSource().isEmpty());
    }

    @Test
    void acceptsExternalTargetWithoutHierarchyDependency() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        List<String> roles = List.of("base", "arm", "tip");
        Map<String, Bone> bindings = new LinkedHashMap<>(rig.bindings());
        bindings.remove("goal");
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(roles, chain,
                IkBindFixtures.externalPosition("goalTarget"));

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), bindings);

        assertTrue(result.isSuccess());
        assertTrue(result.rig().orElseThrow().chains().get(0).targetSource().isEmpty());
    }

    @Test
    void rejectsDependencyOfEveryBoneTargetEvenWhenNoChainReferencesIt() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition chain = IkBindFixtures.basicChain("support", "goalTarget");
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("goalTarget", "goal"),
                IkBindFixtures.bonePosition("unusedTarget", "arm"));
        IkAssetDefinition asset = IkBindFixtures.asset(IkBindFixtures.BASIC_ROLES, List.of(chain), targets,
                List.of());

        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.TARGET_DEPENDENCY);
    }

    @Test
    void rejectsCrossChainTargetSourceDependency() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone baseA = IkBindFixtures.bone("baseA", 0f, 0f, 0f);
        Bone armA = IkBindFixtures.bone("armA", 0f, 1f, 0f);
        Bone tipA = IkBindFixtures.bone("tipA", 0f, 0f, 1f);
        Bone goalA = IkBindFixtures.bone("goalA", -5f, 0f, 0f);
        Bone baseB = IkBindFixtures.bone("baseB", 5f, 0f, 0f);
        Bone armB = IkBindFixtures.bone("armB", 0f, 1f, 0f);
        Bone tipB = IkBindFixtures.bone("tipB", 0f, 0f, 1f);
        Bone goalB = IkBindFixtures.bone("goalB", 5f, 2f, 0f);
        IkBindFixtures.attach(rig, baseA);
        IkBindFixtures.attach(baseA, armA);
        IkBindFixtures.attach(armA, tipA);
        IkBindFixtures.attach(rig, baseB);
        IkBindFixtures.attach(baseB, armB);
        IkBindFixtures.attach(armB, tipB);
        IkBindFixtures.attach(rig, goalA);
        IkBindFixtures.attach(rig, goalB);

        List<String> roles = List.of("baseA", "armA", "tipA", "goalA",
                "baseB", "armB", "tipB", "goalB");
        ChainDefinition chainA = IkBindFixtures.chain("chainA", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
        ChainDefinition chainB = IkBindFixtures.chain("chainB", "baseB",
                List.of(IkBindFixtures.free("baseB"), IkBindFixtures.free("armB")), "tipB", "targetB");
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetA", "goalA"),
                IkBindFixtures.bonePosition("targetB", "tipA"));
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(chainA, chainB), targets, List.of());

        Skeleton skeleton = IkBindFixtures.skeleton(rig, rig, baseA, armA, tipA, goalA,
                baseB, armB, tipB, goalB);
        Map<String, Bone> bindings = IkBindFixtures.mapOf("baseA", baseA, "armA", armA, "tipA", tipA,
                "goalA", goalA, "baseB", baseB, "armB", armB, "tipB", tipB, "goalB", goalB);

        assertFailure(IkRigBinder.bind(asset, skeleton, bindings), IkDiagnostic.Code.TARGET_DEPENDENCY);
    }
}
