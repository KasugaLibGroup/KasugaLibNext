package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

class IkRigBinderDiamondTest {

    private static final List<String> ROLES = List.of("baseA", "armA", "tipA", "goalA",
            "baseB", "armB", "tipB", "goalB");

    private record DiamondRig(Skeleton skeleton, Map<String, Bone> bindings, Bone baseA, Bone baseB) {
    }

    private static DiamondRig diamondRig(float baseBX) {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone baseA = IkBindFixtures.bone("baseA", 0f, 0f, 0f);
        Bone armA = IkBindFixtures.bone("armA", 0f, 1f, 0f);
        Bone tipA = IkBindFixtures.bone("tipA", 0f, 0f, 1f);
        Bone goalA = IkBindFixtures.bone("goalA", 5f, 0f, 0f);
        Bone baseB = IkBindFixtures.bone("baseB", baseBX, 0f, 0f);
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
        Skeleton skeleton = IkBindFixtures.skeleton(rig, rig, baseA, armA, tipA, goalA,
                baseB, armB, tipB, goalB);
        Map<String, Bone> bindings = IkBindFixtures.mapOf("baseA", baseA, "armA", armA, "tipA", tipA,
                "goalA", goalA, "baseB", baseB, "armB", armB, "tipB", tipB, "goalB", goalB);
        return new DiamondRig(skeleton, bindings, baseA, baseB);
    }

    private static ChainDefinition chainA() {
        return IkBindFixtures.chain("chainA", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
    }

    private static ChainDefinition chainB() {
        return IkBindFixtures.chain("chainB", "baseB",
                List.of(IkBindFixtures.free("baseB"), IkBindFixtures.free("armB")), "tipB", "targetB");
    }

    private static IkAssetDefinition asset(List<TargetDefinition> targets, List<DiamondDefinition> diamonds) {
        return IkBindFixtures.asset(ROLES, List.of(chainA(), chainB()), targets, diamonds);
    }

    private static List<TargetDefinition> positionTargets() {
        return List.of(IkBindFixtures.bonePosition("targetA", "goalA"),
                IkBindFixtures.bonePosition("targetB", "goalB"));
    }

    @Test
    void bindsCoincidentDistinctRootsAsValidDiamond() {
        DiamondRig rig = diamondRig(0f);
        DiamondDefinition diamond = new DiamondDefinition("pair", "chainA", "chainB", 16, 0.001f);

        IkBindResult result = IkRigBinder.bind(asset(positionTargets(), List.of(diamond)),
                rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess());
        BoundIkRig bound = result.rig().orElseThrow();
        assertEquals(2, bound.chains().size());
        assertEquals("chainA", bound.chains().get(0).id());
        assertEquals("chainB", bound.chains().get(1).id());
        assertSame(rig.baseA(), bound.chains().get(0).root());
        assertSame(rig.baseB(), bound.chains().get(1).root());
    }

    @Test
    void rejectsRootPivotsOutsideDiamondTolerance() {
        DiamondRig rig = diamondRig(0.5f);
        DiamondDefinition diamond = new DiamondDefinition("pair", "chainA", "chainB", 16, 0.001f);

        assertFailure(IkRigBinder.bind(asset(positionTargets(), List.of(diamond)),
                rig.skeleton(), rig.bindings()), IkDiagnostic.Code.INVALID_DIAMOND);
    }

    @Test
    void rejectsDiamondBranchesWithSameRootBone() {
        DiamondRig rig = diamondRig(0f);
        ChainDefinition again = IkBindFixtures.chain("chainB", "baseA",
                List.of(IkBindFixtures.free("baseA"), IkBindFixtures.free("armA")), "tipA", "targetA");
        IkAssetDefinition asset = IkBindFixtures.asset(ROLES, List.of(chainA(), again),
                List.of(IkBindFixtures.bonePosition("targetA", "goalA")),
                List.of(new DiamondDefinition("pair", "chainA", "chainB", 16, 0.001f)));

        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.INVALID_DIAMOND);
    }

    @Test
    void rejectsDiamondBranchWithPoseTask() {
        DiamondRig rig = diamondRig(0f);
        List<TargetDefinition> poseTargets = List.of(
                IkBindFixtures.bonePoseWithoutOrientation("targetA", "goalA"),
                IkBindFixtures.bonePoseWithoutOrientation("targetB", "goalB"));
        DiamondDefinition diamond = new DiamondDefinition("pair", "chainA", "chainB", 16, 0.001f);

        assertFailure(IkRigBinder.bind(asset(poseTargets, List.of(diamond)),
                rig.skeleton(), rig.bindings()), IkDiagnostic.Code.INVALID_DIAMOND);
    }

    @Test
    void rejectsChainBelongingToTwoDiamondGroups() {
        DiamondRig rig = diamondRig(0f);
        List<DiamondDefinition> diamonds = List.of(
                new DiamondDefinition("pair", "chainA", "chainB", 16, 0.001f),
                new DiamondDefinition("pair2", "chainA", "chainB", 16, 0.001f));

        assertFailure(IkRigBinder.bind(asset(positionTargets(), diamonds),
                rig.skeleton(), rig.bindings()), IkDiagnostic.Code.INVALID_DIAMOND);
    }

    @Test
    void rejectsEffectiveGroupIdCollidingWithChainId() {
        DiamondRig rig = diamondRig(0f);
        DiamondDefinition diamond = new DiamondDefinition("chainA", "chainA", "chainB", 16, 0.001f);

        assertFailure(IkRigBinder.bind(asset(positionTargets(), List.of(diamond)),
                rig.skeleton(), rig.bindings()), IkDiagnostic.Code.INVALID_DIAMOND);
    }
}
