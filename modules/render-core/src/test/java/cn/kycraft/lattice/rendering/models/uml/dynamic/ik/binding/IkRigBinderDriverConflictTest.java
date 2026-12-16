package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

class IkRigBinderDriverConflictTest {

    @Test
    void rejectsSharedDrivenBoneBetweenChains() {
        Bone rig = IkBindFixtures.bone("rig", 0f, 0f, 0f);
        Bone base = IkBindFixtures.bone("base", 0f, 0f, 0f);
        Bone arm = IkBindFixtures.bone("arm", 0f, 1f, 0f);
        Bone tip = IkBindFixtures.bone("tip", 0f, 0f, 1f);
        Bone end = IkBindFixtures.bone("end", 0f, 0f, 1f);
        Bone goalA = IkBindFixtures.bone("goalA", -5f, 0f, 0f);
        Bone goalB = IkBindFixtures.bone("goalB", 5f, 0f, 0f);
        IkBindFixtures.attach(rig, base);
        IkBindFixtures.attach(base, arm);
        IkBindFixtures.attach(arm, tip);
        IkBindFixtures.attach(tip, end);
        IkBindFixtures.attach(rig, goalA);
        IkBindFixtures.attach(rig, goalB);

        List<String> roles = List.of("base", "arm", "tip", "end", "goalA", "goalB");
        ChainDefinition chainA = IkBindFixtures.chain("chainA", "base",
                List.of(IkBindFixtures.free("base"), IkBindFixtures.free("arm")), "tip", "targetA");
        ChainDefinition chainB = IkBindFixtures.chain("chainB", "arm",
                List.of(IkBindFixtures.free("arm"), IkBindFixtures.free("tip")), "end", "targetB");
        List<TargetDefinition> targets = List.of(
                IkBindFixtures.bonePosition("targetA", "goalA"),
                IkBindFixtures.bonePosition("targetB", "goalB"));
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(chainA, chainB), targets, List.of());

        Skeleton skeleton = IkBindFixtures.skeleton(rig, rig, base, arm, tip, end, goalA, goalB);
        Map<String, Bone> bindings = IkBindFixtures.mapOf("base", base, "arm", arm, "tip", tip,
                "end", end, "goalA", goalA, "goalB", goalB);

        assertFailure(IkRigBinder.bind(asset, skeleton, bindings), IkDiagnostic.Code.DRIVER_CONFLICT);
    }
}
