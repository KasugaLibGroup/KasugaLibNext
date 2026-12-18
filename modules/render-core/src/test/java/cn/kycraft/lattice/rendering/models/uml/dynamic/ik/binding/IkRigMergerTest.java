package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

class IkRigMergerTest {

    @Test
    void firstMountAcceptsTargetSourceInEarlierChainDriverSubtree() {
        Scene scene = scene();
        ChainDefinition arm = IkBindFixtures.chain("arm1", "oldBase",
                List.of(IkBindFixtures.free("oldBase")), "oldTip", "targetArm");
        ChainDefinition second = IkBindFixtures.chain("arm2", "newBase",
                List.of(IkBindFixtures.free("newBase")), "newTip", "targetSecond");
        List<String> roles = List.of("oldBase", "oldTip", "oldTarget", "newBase", "newTip", "newTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(arm, second),
                List.of(IkBindFixtures.bonePosition("targetArm", "oldTarget"),
                        IkBindFixtures.bonePosition("targetSecond", "newTarget")),
                List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "oldBase", scene.oldBase(), "oldTip", scene.oldTip(), "oldTarget", scene.neutralOld(),
                "newBase", scene.newBase(), "newTip", scene.newTip(), "newTarget", scene.underOld());
        IkBindResult result = IkRigBinder.bind(asset, scene.skeleton(), bindings);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        BoundIkRig bound = result.rig().orElseThrow();

        BoundIkRig merged = IkRigMerger.merge(scene.skeleton(), null, bound);

        assertNotNull(merged);
        assertEquals(List.of("arm1", "arm2"),
                merged.chains().stream().map(BoundIkChain::id).toList());
        assertEquals(roles, merged.definition().roles());
        assertEquals(List.of("targetArm", "targetSecond"),
                merged.definition().targets().stream().map(TargetDefinition::id).toList());
        assertTrue(merged.chains().get(1).targetSource().get() == scene.underOld());
        assertEquals(scene.skeleton(), merged.skeleton());

        scene.skeleton().addIkRig(bound);
        assertEquals(List.of("arm1", "arm2"),
                scene.skeleton().getIkRig().chains().stream().map(BoundIkChain::id).toList());
    }

    @Test
    void firstMountAcceptsTargetSourceEqualToEarlierChainDriverBone() {
        Scene scene = scene();
        ChainDefinition arm = IkBindFixtures.chain("arm1", "oldBase",
                List.of(IkBindFixtures.free("oldBase")), "oldTip", "targetArm");
        ChainDefinition second = IkBindFixtures.chain("arm2", "newBase",
                List.of(IkBindFixtures.free("newBase")), "newTip", "targetSecond");
        List<String> roles = List.of("oldBase", "oldTip", "oldTarget", "newBase", "newTip", "newTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(arm, second),
                List.of(IkBindFixtures.bonePosition("targetArm", "oldTarget"),
                        IkBindFixtures.bonePosition("targetSecond", "oldBase")),
                List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "oldBase", scene.oldBase(), "oldTip", scene.oldTip(), "oldTarget", scene.neutralOld(),
                "newBase", scene.newBase(), "newTip", scene.newTip(), "newTarget", scene.neutralNew());
        IkBindResult result = IkRigBinder.bind(asset, scene.skeleton(), bindings);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));

        BoundIkRig merged = IkRigMerger.merge(scene.skeleton(), null, result.rig().orElseThrow());

        assertEquals(List.of("arm1", "arm2"),
                merged.chains().stream().map(BoundIkChain::id).toList());
    }

    @Test
    void mergeAllowsInjectedDependencyOnLegacyDriver() {
        Scene scene = scene();
        BoundIkRig legacy = bindLegacy(scene, scene.neutralOld());
        BoundIkRig injected = bindInjected(scene, scene.underOld());

        BoundIkRig merged = IkRigMerger.merge(scene.skeleton(), legacy, injected);

        assertNotNull(merged);
        assertEquals(List.of("old", "new"),
                merged.chains().stream().map(BoundIkChain::id).toList());
        assertEquals(List.of("oldBase", "oldTip", "oldTarget", "newBase", "newTip", "newTarget"),
                merged.definition().roles());
        assertTrue(merged.chains().get(1).targetSource().get() == scene.underOld());
    }

    @Test
    void mergeRejectsLegacyChainDependingOnLaterInjectedDriver() {
        Scene scene = scene();
        BoundIkRig legacy = bindLegacy(scene, scene.underNew());
        BoundIkRig injected = bindInjected(scene, scene.neutralNew());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> IkRigMerger.merge(scene.skeleton(), legacy, injected));

        assertTrue(error.getMessage().contains("IK target dependency"), error.getMessage());
    }

    @Test
    void mergeRejectsCrossRigDependencyCycle() {
        Scene scene = scene();
        BoundIkRig legacy = bindLegacy(scene, scene.underNew());
        BoundIkRig injected = bindInjected(scene, scene.underOld());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> IkRigMerger.merge(scene.skeleton(), legacy, injected));

        assertTrue(error.getMessage().contains("IK target dependency"), error.getMessage());
    }

    @Test
    void mergeRejectsNonLegacySelfDependency() {
        Scene scene = scene();
        BoundIkRig legacy = bindLegacy(scene, scene.neutralOld());
        BoundIkRig self = manualInjectedRig(scene, Optional.of(scene.underNew()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> IkRigMerger.merge(scene.skeleton(), legacy, self));

        assertTrue(error.getMessage().contains("IK target dependency"), error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> IkRigMerger.merge(scene.skeleton(), null, self));
    }

    @Test
    void preservesLegacyProfileSelfDependencyExemption() {
        Scene scene = scene();
        BoundIkRig legacySelf = bindLegacy(scene, scene.underOld());

        BoundIkRig merged = IkRigMerger.merge(scene.skeleton(), null, legacySelf);
        assertEquals(List.of("old"),
                merged.chains().stream().map(BoundIkChain::id).toList());

        BoundIkRig combined = IkRigMerger.merge(scene.skeleton(), legacySelf,
                bindInjected(scene, scene.neutralNew()));
        assertEquals(List.of("old", "new"),
                combined.chains().stream().map(BoundIkChain::id).toList());
    }

    @Test
    void preservesLegacyProfileExemptionBetweenTwoLegacyChainsSharingDriverAndLoad() {
        Scene scene = scene();
        ChainDefinition first = new ChainDefinition("arm", "oldBase",
                List.of(IkBindFixtures.free("oldBase")), "oldTip", null, null, "targetOld",
                SolverSettings.calikoDefaults(), FailurePolicy.LEGACY_BEST_FINITE,
                PosePolicy.LEGACY_REPLACE_LOCAL);
        ChainDefinition second = new ChainDefinition("manual", "oldBase",
                List.of(IkBindFixtures.free("oldBase")), "oldTip", null, null, "targetManual",
                SolverSettings.calikoDefaults(), FailurePolicy.LEGACY_BEST_FINITE,
                PosePolicy.LEGACY_REPLACE_LOCAL);
        List<String> roles = List.of("oldBase", "oldTip", "oldTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(first, second),
                List.of(IkBindFixtures.bonePosition("targetOld", "oldTarget"),
                        IkBindFixtures.bonePosition("targetManual", "oldTarget")),
                List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "oldBase", scene.oldBase(), "oldTip", scene.oldTip(),
                "oldTarget", scene.underOld());
        IkBindResult result = IkRigBinder.bind(asset, scene.skeleton(), bindings);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        BoundIkRig bound = result.rig().orElseThrow();

        BoundIkRig merged = IkRigMerger.merge(scene.skeleton(), null, bound);

        assertEquals(List.of("arm", "manual"),
                merged.chains().stream().map(BoundIkChain::id).toList());
    }

    private static BoundIkRig bindLegacy(Scene scene, Bone targetBone) {
        ChainDefinition chain = new ChainDefinition("old", "oldBase",
                List.of(IkBindFixtures.free("oldBase")), "oldTip", null, null, "targetOld",
                SolverSettings.calikoDefaults(), FailurePolicy.LEGACY_BEST_FINITE,
                PosePolicy.LEGACY_REPLACE_LOCAL);
        TargetDefinition target = IkBindFixtures.bonePosition("targetOld", "oldTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(List.of("oldBase", "oldTip", "oldTarget"),
                List.of(chain), List.of(target), List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "oldBase", scene.oldBase(), "oldTip", scene.oldTip(), "oldTarget", targetBone);
        IkBindResult result = IkRigBinder.bind(asset, scene.skeleton(), bindings);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static BoundIkRig bindInjected(Scene scene, Bone targetBone) {
        ChainDefinition chain = IkBindFixtures.chain("new", "newBase",
                List.of(IkBindFixtures.free("newBase")), "newTip", "targetNew");
        TargetDefinition target = IkBindFixtures.bonePosition("targetNew", "newTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(List.of("newBase", "newTip", "newTarget"),
                List.of(chain), List.of(target), List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "newBase", scene.newBase(), "newTip", scene.newTip(), "newTarget", targetBone);
        IkBindResult result = IkRigBinder.bind(asset, scene.skeleton(), bindings);
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static BoundIkRig manualInjectedRig(Scene scene, Optional<Bone> targetSource) {
        ChainDefinition chain = IkBindFixtures.chain("new", "newBase",
                List.of(IkBindFixtures.free("newBase")), "newTip", "targetNew");
        TargetDefinition target = IkBindFixtures.bonePosition("targetNew", "newTarget");
        List<String> roles = List.of("newBase", "newTip", "newTarget");
        IkAssetDefinition asset = IkBindFixtures.asset(roles, List.of(chain), List.of(target), List.of());
        Map<String, Bone> bindings = IkBindFixtures.mapOf(
                "newBase", scene.newBase(), "newTip", scene.newTip(),
                "newTarget", targetSource.orElse(scene.neutralNew()));
        BoundIkChain bound = new BoundIkChain(chain, "new", scene.newBase(),
                List.of(scene.newBase()), scene.newTip(), targetSource);
        return new BoundIkRig(asset, scene.skeleton(), bindings, List.of(bound));
    }

    private record Scene(Skeleton skeleton, Bone oldBase, Bone oldTip, Bone newBase, Bone newTip,
            Bone neutralOld, Bone neutralNew, Bone underOld, Bone underNew) {
    }

    private static Scene scene() {
        Bone root = IkBindFixtures.bone("root", 0f, 0f, 0f);
        Bone oldBase = IkBindFixtures.bone("oldBase", 0f, 0f, 0f);
        Bone oldTip = IkBindFixtures.bone("oldTip", 0f, 1f, 0f);
        Bone underOld = IkBindFixtures.bone("underOld", 0f, 0f, 1f);
        Bone newBase = IkBindFixtures.bone("newBase", 3f, 0f, 0f);
        Bone newTip = IkBindFixtures.bone("newTip", 3f, 1f, 0f);
        Bone underNew = IkBindFixtures.bone("underNew", 3f, 0f, 1f);
        Bone neutralOld = IkBindFixtures.bone("neutralOld", -3f, 0f, 0f);
        Bone neutralNew = IkBindFixtures.bone("neutralNew", 6f, 0f, 0f);
        IkBindFixtures.attach(root, oldBase);
        IkBindFixtures.attach(oldBase, oldTip);
        IkBindFixtures.attach(oldBase, underOld);
        IkBindFixtures.attach(root, newBase);
        IkBindFixtures.attach(newBase, newTip);
        IkBindFixtures.attach(newBase, underNew);
        IkBindFixtures.attach(root, neutralOld);
        IkBindFixtures.attach(root, neutralNew);
        Skeleton skeleton = IkBindFixtures.skeleton(root, root, oldBase, oldTip, underOld,
                newBase, newTip, underNew, neutralOld, neutralNew);
        return new Scene(skeleton, oldBase, oldTip, newBase, newTip,
                neutralOld, neutralNew, underOld, underNew);
    }
}
