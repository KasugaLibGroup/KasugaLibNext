package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

class IkRigBinderHierarchyTest {

    private static IkBindResult bind(List<String> roles, ChainDefinition chain,
            Map<String, Bone> bindings, Bone root, List<Bone> bones) {
        Skeleton skeleton = IkBindFixtures.skeleton(root, bones);
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(roles, chain,
                IkBindFixtures.bonePosition("goalTarget", "goal"));
        return IkRigBinder.bind(asset, skeleton, bindings);
    }

    @Test
    void rejectsReversedAncestry() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, arm);
        IkBindFixtures.attach(arm, base);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(rig, goal);

        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, chain,
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal)), IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsSiblingLinkInsteadOfDirectAncestor() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(rig, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(rig, goal);

        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, chain,
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal)), IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsSkippedAncestry() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone end = IkBindFixtures.bone("end", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(tip, end);
        IkBindFixtures.attach(rig, goal);

        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("tip")), "end", "goalTarget");
        List<String> roles = List.of("base", "tip", "end", "goal");

        assertFailure(bind(roles, chain,
                IkBindFixtures.mapOf("base", base, "tip", tip, "end", end, "goal", goal), rig,
                List.of(rig, base, arm, tip, end, goal)), IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsEffectorThatIsNotChildOfLastLink() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(rig, tip);
        IkBindFixtures.attach(rig, goal);

        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "goalTarget");

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, chain,
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal)), IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsEffectorEqualToOneOfTheLinks() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        ChainDefinition chain = IkBindFixtures.chain("support", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "arm", "goalTarget");
        IkAssetDefinition asset = IkBindFixtures.singleChainAsset(IkBindFixtures.BASIC_ROLES, chain,
                IkBindFixtures.bonePosition("goalTarget", "goal"));

        assertFailure(IkRigBinder.bind(asset, rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void detectsChildCycleWithoutHanging() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        rig.tip().setChildren(new Bone[] { rig.rig() });
        rig.rig().setParent(rig.tip());

        IkBindResult result = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                Duration.ofSeconds(5),
                () -> IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), rig.bindings()));

        assertFailure(result, IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsContradictoryParentLink() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        rig.base().setParent(rig.goal());

        assertFailure(IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), rig.bindings()),
                IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsDisconnectedBone() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        Bone island = IkBindFixtures.bone("island", 9f, 9f, 9f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(rig, goal);

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal, island)), IkDiagnostic.Code.INVALID_HIERARCHY);
    }

    @Test
    void rejectsZeroLengthInteriorSegment() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 0f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(rig, goal);

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal)), IkDiagnostic.Code.ZERO_LENGTH_SEGMENT);
    }

    @Test
    void rejectsZeroLengthFinalSegmentToEffector() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 0f);
        Bone goal = IkBindFixtures.bone("goal", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(rig, goal);

        assertFailure(bind(IkBindFixtures.BASIC_ROLES, IkBindFixtures.basicChain("support", "goalTarget"),
                IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip, "goal", goal), rig,
                List.of(rig, base, arm, tip, goal)), IkDiagnostic.Code.ZERO_LENGTH_SEGMENT);
    }

    @Test
    void acceptsNonzeroSegmentsThroughSkeletonBindingTransforms() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkBindResult result = IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess());
        assertEquals(2, result.rig().orElseThrow().chains().get(0).links().size());
        assertTrue(result.diagnostics().isEmpty());
    }
}
