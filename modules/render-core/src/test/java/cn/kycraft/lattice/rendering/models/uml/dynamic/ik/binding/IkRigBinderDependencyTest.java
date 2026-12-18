package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void acceptsAcyclicDownstreamTargetsInsideUpstreamDriverSubtreesInTopologicalOrder() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone armBase = IkBindFixtures.bone("armBase", 0f, 0f, 0f);
        Bone armLink = IkBindFixtures.bone("armLink", 0f, 1f, 0f);
        Bone armTip = IkBindFixtures.bone("armTip", 0f, 0f, 1f);
        Bone cantilever = IkBindFixtures.bone("cantilever", 0.5f, 0f, 0f);
        Bone goal1 = IkBindFixtures.bone("goal1", 5f, 0f, 0f);
        Bone outerRoot = IkBindFixtures.bone("outerRoot", 0f, 3f, 0f);
        Bone outerGroup = IkBindFixtures.bone("outerGroup", 0f, 1f, 0f);
        Bone outerTip = IkBindFixtures.bone("outerTip", 0f, 0f, 1f);
        Bone goal2 = IkBindFixtures.bone("goal2", 0.2f, 0f, 0f);
        Bone innerRoot = IkBindFixtures.bone("innerRoot", 0f, -3f, 0f);
        Bone innerArm = IkBindFixtures.bone("innerArm", 0f, 1f, 0f);
        Bone innerTip = IkBindFixtures.bone("innerTip", 0f, 0f, 1f);
        IkBindFixtures.attach(rig, armBase);
        IkBindFixtures.attach(armBase, armLink);
        IkBindFixtures.attach(armLink, armTip);
        IkBindFixtures.attach(armLink, cantilever);
        IkBindFixtures.attach(rig, goal1);
        IkBindFixtures.attach(rig, outerRoot);
        IkBindFixtures.attach(outerRoot, outerGroup);
        IkBindFixtures.attach(outerGroup, outerTip);
        IkBindFixtures.attach(outerGroup, goal2);
        IkBindFixtures.attach(rig, innerRoot);
        IkBindFixtures.attach(innerRoot, innerArm);
        IkBindFixtures.attach(innerArm, innerTip);

        List<String> roles = List.of("armBase", "armLink", "armTip", "cantilever", "goal1",
                "outerRoot", "outerGroup", "outerTip", "goal2", "innerRoot", "innerArm", "innerTip");
        ChainDefinition arm = IkBindFixtures.chain("arm1", "armBase",
                List.of(IkBindFixtures.free("armBase"), IkBindFixtures.free("armLink")), "armTip", "targetArm");
        ChainDefinition attach = IkBindFixtures.chain("attach", "outerRoot",
                List.of(IkBindFixtures.free("outerRoot"), IkBindFixtures.free("outerGroup")), "outerTip", "targetAttach");
        ChainDefinition internal = IkBindFixtures.chain("internal", "innerRoot",
                List.of(IkBindFixtures.free("innerRoot"), IkBindFixtures.free("innerArm")), "innerTip", "targetInternal");
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetArm", "goal1"),
                IkBindFixtures.bonePosition("targetAttach", "cantilever"),
                IkBindFixtures.bonePosition("targetInternal", "goal2"));
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(arm, attach, internal), targets, List.of());
        Skeleton skeleton = IkBindFixtures.skeleton(rig, rig, armBase, armLink, armTip, cantilever, goal1,
                outerRoot, outerGroup, outerTip, goal2, innerRoot, innerArm, innerTip);
        Map<String, Bone> bindings = IkBindFixtures.mapOf("armBase", armBase, "armLink", armLink,
                "armTip", armTip, "cantilever", cantilever, "goal1", goal1, "outerRoot", outerRoot,
                "outerGroup", outerGroup, "outerTip", outerTip, "goal2", goal2, "innerRoot", innerRoot,
                "innerArm", innerArm, "innerTip", innerTip);

        IkBindResult result = IkRigBinder.bind(asset, skeleton, bindings);

        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void preservesLegacyProfileExemptionForTargetInsideDriverSubtree() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition legacy = new ChainDefinition("legacy", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", null, null,
                "goalTarget", cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings.calikoDefaults(),
                cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy.LEGACY_BEST_FINITE,
                cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy.LEGACY_REPLACE_LOCAL);
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, legacy,
                IkBindFixtures.bonePosition("goalTarget", "arm"));

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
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
    void acceptsUnreferencedBoneTargetInDriverSubtree() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition chain = IkBindFixtures.basicChain("support", "goalTarget");
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("goalTarget", "goal"),
                IkBindFixtures.bonePosition("unusedTarget", "arm"));
        IkAssetDefinition asset = IkBindFixtures.asset(IkBindFixtures.BASIC_ROLES, List.of(chain), targets,
                List.of());

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void acceptsCrossChainTargetSourceDependencyInTopologicalOrder() {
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

        IkBindResult result = IkRigBinder.bind(asset, skeleton, bindings);

        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void rejectsTwoChainDependencyCycleWithCompletePath() {
        CycleRig cycleRig = twoBranchRig();
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetA", "armB"),
                IkBindFixtures.bonePosition("targetB", "armA"));
        ChainDefinition chainA = IkBindFixtures.chain("chainA", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
        ChainDefinition chainB = IkBindFixtures.chain("chainB", "baseB",
                List.of(IkBindFixtures.free("baseB"), IkBindFixtures.free("armB")), "tipB", "targetB");
        IkAssetDefinition asset = IkBindFixtures.asset(cycleRig.roles(), List.of(chainA, chainB), targets,
                List.of());

        IkBindResult result = IkRigBinder.bind(asset, cycleRig.skeleton(), cycleRig.bindings());

        assertFailure(result, IkDiagnostic.Code.TARGET_DEPENDENCY);
        assertTrue(result.diagnostics().get(0).message().contains("chainA -> chainB -> chainA"),
                result.diagnostics().get(0).message());
    }

    @Test
    void rejectsThreeChainDependencyCycleWithCompletePath() {
        CycleRig branches = twoBranchRig();
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetA", "armB"),
                IkBindFixtures.bonePosition("targetB", "armC"),
                IkBindFixtures.bonePosition("targetC", "armA"));
        ChainDefinition chainA = IkBindFixtures.chain("chainA", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
        ChainDefinition chainB = IkBindFixtures.chain("chainB", "baseB",
                List.of(IkBindFixtures.free("baseB"), IkBindFixtures.free("armB")), "tipB", "targetB");
        ChainDefinition chainC = IkBindFixtures.chain("chainC", "baseC",
                List.of(IkBindFixtures.free("baseC"), IkBindFixtures.free("armC")), "tipC", "targetC");
        IkAssetDefinition asset = IkBindFixtures.asset(branches.roles(),
                List.of(chainA, chainB, chainC), targets, List.of());

        IkBindResult result = IkRigBinder.bind(asset, branches.skeleton(), branches.bindings());

        assertFailure(result, IkDiagnostic.Code.TARGET_DEPENDENCY);
        assertTrue(result.diagnostics().get(0).message().contains("chainA -> chainB -> chainC -> chainA"),
                result.diagnostics().get(0).message());
    }

    @Test
    void rejectsDependentChainDeclaredBeforeItsDependency() {
        CycleRig branches = twoBranchRig();
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetA", "armB"),
                IkBindFixtures.bonePosition("targetB", "goalB"));
        ChainDefinition chainA = IkBindFixtures.chain("chainA", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
        ChainDefinition chainB = IkBindFixtures.chain("chainB", "baseB",
                List.of(IkBindFixtures.free("baseB"), IkBindFixtures.free("armB")), "tipB", "targetB");
        IkAssetDefinition asset = IkBindFixtures.asset(branches.roles(), List.of(chainA, chainB), targets,
                List.of());

        IkBindResult result = IkRigBinder.bind(asset, branches.skeleton(), branches.bindings());

        assertFailure(result, IkDiagnostic.Code.TARGET_DEPENDENCY);
        assertEquals(
                "chain 'chainA' depends on chain 'chainB' through BONE target 'targetA'; "
                        + "chain 'chainB' must be declared before chain 'chainA'",
                result.diagnostics().get(0).message());
        assertEquals("$.chains[chainA]", result.diagnostics().get(0).path());
    }

    private record CycleRig(List<String> roles, Skeleton skeleton, Map<String, Bone> bindings) {
    }

    private static CycleRig twoBranchRig() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone baseA = IkBindFixtures.bone("baseA", 0f, 0f, 0f);
        Bone armA = IkBindFixtures.bone("armA", 0f, 1f, 0f);
        Bone tipA = IkBindFixtures.bone("tipA", 0f, 0f, 1f);
        Bone baseB = IkBindFixtures.bone("baseB", 0f, 3f, 0f);
        Bone armB = IkBindFixtures.bone("armB", 0f, 1f, 0f);
        Bone tipB = IkBindFixtures.bone("tipB", 0f, 0f, 1f);
        Bone baseC = IkBindFixtures.bone("baseC", 0f, 6f, 0f);
        Bone armC = IkBindFixtures.bone("armC", 0f, 1f, 0f);
        Bone tipC = IkBindFixtures.bone("tipC", 0f, 0f, 1f);
        Bone goalB = IkBindFixtures.bone("goalB", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, baseA);
        IkBindFixtures.attach(baseA, armA);
        IkBindFixtures.attach(armA, tipA);
        IkBindFixtures.attach(rig, baseB);
        IkBindFixtures.attach(baseB, armB);
        IkBindFixtures.attach(armB, tipB);
        IkBindFixtures.attach(rig, baseC);
        IkBindFixtures.attach(baseC, armC);
        IkBindFixtures.attach(armC, tipC);
        IkBindFixtures.attach(rig, goalB);
        List<String> roles = List.of("baseA", "armA", "tipA", "baseB", "armB", "tipB",
                "baseC", "armC", "tipC", "goalB");
        Skeleton skeleton = IkBindFixtures.skeleton(rig, rig, baseA, armA, tipA, baseB, armB, tipB,
                baseC, armC, tipC, goalB);
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "baseA", baseA, "armA", armA, "tipA", tipA,
                "baseB", baseB, "armB", armB, "tipB", tipB,
                "baseC", baseC, "armC", armC, "tipC", tipC,
                "goalB", goalB);
        return new CycleRig(roles, skeleton, bindings);
    }
}
