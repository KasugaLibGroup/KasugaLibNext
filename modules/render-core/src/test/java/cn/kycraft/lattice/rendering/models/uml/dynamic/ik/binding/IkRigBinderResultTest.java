package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import static cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindAssertions.assertFailure;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkParseOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkParseResult;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics;

class IkRigBinderResultTest {

    @Test
    void defaultsAndOptionsAreNonnull() {
        assertEquals("", IkBindOptions.defaults().chainPrefix());
        assertEquals("", new IkBindOptions(null).chainPrefix());
        assertEquals("ns:", new IkBindOptions("ns:").chainPrefix());
    }

    @Test
    void prefixesEffectiveChainIdWithoutChangingDefinition() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.basicAsset();

        IkBindResult result = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings(),
                new IkBindOptions("ns:"));

        assertTrue(result.isSuccess());
        BoundIkRig bound = result.rig().orElseThrow();
        assertEquals("ns:support", bound.chains().get(0).id());
        assertEquals("support", asset.chains().get(0).id());
        assertEquals("support", bound.chains().get(0).definition().id());
        assertEquals("goalTarget", asset.targets().get(0).id());
        assertTrue(bound.chain("ns:support").isPresent());
        assertTrue(bound.chain("support").isEmpty());
        assertSame(rig.goal(), bound.chains().get(0).targetSource().orElseThrow());
    }

    @Test
    void sameDefinitionBindsIndependentlyToTwoSkeletons() {
        IkBindFixtures.Rig first = IkBindFixtures.basicRig();
        IkBindFixtures.Rig second = IkBindFixtures.basicRig();
        IkAssetDefinition asset = IkBindFixtures.basicAsset();

        IkBindResult firstResult = IkRigBinder.bind(asset, first.skeleton(), first.bindings());
        IkBindResult secondResult = IkRigBinder.bind(asset, second.skeleton(), second.bindings());

        assertTrue(firstResult.isSuccess());
        assertTrue(secondResult.isSuccess());
        BoundIkRig firstBound = firstResult.rig().orElseThrow();
        BoundIkRig secondBound = secondResult.rig().orElseThrow();
        assertNotSame(firstBound, secondBound);
        assertSame(asset, firstBound.definition());
        assertSame(asset, secondBound.definition());
        assertSame(first.base(), firstBound.chains().get(0).root());
        assertSame(second.base(), secondBound.chains().get(0).root());
        assertSame(first.goal(), firstBound.chains().get(0).targetSource().orElseThrow());
        assertSame(second.goal(), secondBound.chains().get(0).targetSource().orElseThrow());
    }

    @Test
    void roleBindingsAreDefensivelyCopiedAndImmutable() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Map<String, Bone> input = new LinkedHashMap<>(rig.bindings());

        IkBindResult result = IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), input);
        assertTrue(result.isSuccess());
        BoundIkRig bound = result.rig().orElseThrow();
        input.clear();

        assertTrue(bound.roleBindings().containsKey("goal"));
        assertThrows(UnsupportedOperationException.class,
                () -> bound.roleBindings().put("ghost", rig.rig()));
        assertThrows(UnsupportedOperationException.class,
                () -> bound.chains().add(bound.chains().get(0)));
        assertThrows(UnsupportedOperationException.class,
                () -> bound.chains().get(0).links().add(rig.rig()));
        assertThrows(UnsupportedOperationException.class,
                () -> result.diagnostics().add(new IkDiagnostic(IkDiagnostic.Severity.ERROR,
                        IkDiagnostic.Code.INVALID_VALUE, "$", "x")));
    }

    @Test
    void resultInvariantsRejectSuccessWithErrorAndFailureWithoutError() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        BoundIkRig bound = IkRigBinder.bind(IkBindFixtures.basicAsset(), rig.skeleton(), rig.bindings())
                .rig().orElseThrow();
        IkDiagnostic error = new IkDiagnostic(IkDiagnostic.Severity.ERROR,
                IkDiagnostic.Code.INVALID_VALUE, "$", "x");

        assertThrows(IllegalArgumentException.class,
                () -> new IkBindResult(Optional.of(bound), List.of(error)));
        assertThrows(IllegalArgumentException.class,
                () -> new IkBindResult(Optional.empty(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> IkBindResult.success(null));
        assertThrows(IllegalArgumentException.class, () -> IkBindResult.failure(null));
    }

    @Test
    void bindDoesNotMutateSkeletonOrDefinitionOnSuccessOrFailure() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        Skeleton skeleton = rig.skeleton();
        IkAssetDefinition asset = IkBindFixtures.basicAsset();
        Bone[] bones = skeleton.getBones();

        IdentityHashMap<Bone, Transform> transforms = new IdentityHashMap<>();
        IdentityHashMap<Bone, float[]> matrices = new IdentityHashMap<>();
        IdentityHashMap<Bone, Bone> parents = new IdentityHashMap<>();
        IdentityHashMap<Bone, Bone[]> children = new IdentityHashMap<>();
        IdentityHashMap<Bone, Integer> indices = new IdentityHashMap<>();
        IdentityHashMap<Bone, Boolean> visibility = new IdentityHashMap<>();
        for (Bone bone : bones) {
            transforms.put(bone, bone.getTransform());
            matrices.put(bone, bone.getTransform().transform().get(new float[16]));
            parents.put(bone, bone.getParent());
            children.put(bone, bone.getChildren());
            indices.put(bone, bone.getIndex());
            visibility.put(bone, bone.isVisible());
        }
        SkeletonDynamics dynamics = skeleton.getDynamics();
        Transform skeletonTransform = skeleton.getTransform();

        IkBindResult success = IkRigBinder.bind(asset, skeleton, rig.bindings());
        assertTrue(success.isSuccess());
        assertSame(asset, success.rig().orElseThrow().definition());
        Map<String, Bone> brokenBindings = new LinkedHashMap<>(rig.bindings());
        brokenBindings.remove("goal");
        assertFailure(IkRigBinder.bind(asset, skeleton, brokenBindings),
                IkDiagnostic.Code.ROLE_BINDING_MISMATCH);

        assertSame(bones, skeleton.getBones());
        assertSame(rig.rig(), skeleton.getRoot());
        assertSame(dynamics, skeleton.getDynamics());
        assertSame(skeletonTransform, skeleton.getTransform());
        for (Bone bone : bones) {
            assertSame(transforms.get(bone), bone.getTransform());
            assertArrayEquals(matrices.get(bone), bone.getTransform().transform().get(new float[16]));
            assertSame(parents.get(bone), bone.getParent());
            assertSame(children.get(bone), bone.getChildren());
            assertEquals(indices.get(bone), bone.getIndex());
            assertEquals(visibility.get(bone), bone.isVisible());
        }
        assertEquals(IkBindFixtures.BASIC_ROLES, asset.roles());
    }

    @Test
    void parsesJsonThenBindsToSyntheticSkeleton() {
        IkBindFixtures.Rig rig = IkBindFixtures.basicRig();
        IkParseResult parsed = IkAssetParser.parse(JSON_ASSET, IkParseOptions.defaults());
        assertTrue(parsed.isSuccess(), () -> parsed.diagnostics().toString());
        IkAssetDefinition definition = parsed.definition().orElseThrow();

        IkBindResult result = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());

        assertTrue(result.isSuccess(), () -> result.diagnostics().toString());
        BoundIkRig bound = result.rig().orElseThrow();
        BoundIkChain chain = bound.chains().get(0);
        assertEquals("support", chain.id());
        assertEquals("support", chain.definition().id());
        assertSame(rig.base(), chain.root());
        assertEquals(List.of(rig.base(), rig.arm()), chain.links());
        assertSame(rig.tip(), chain.effector());
        assertSame(rig.goal(), chain.targetSource().orElseThrow());
        assertFalse(bound.roleBindings().isEmpty());
    }

    private static final String JSON_ASSET = """
            {
              "format_version": 1,
              "units": {"length": "pixel", "angle": "degree"},
              "roles": ["base", "arm", "tip", "goal"],
              "chains": [{
                "id": "support",
                "root": "base",
                "links": [
                  {"role": "base", "type": "FREE_ROTATION", "reference": "INPUT"},
                  {"role": "arm", "type": "LEGACY_EULER", "reference": "INPUT",
                   "legacy_euler_min": [-90, -45, -30],
                   "legacy_euler_max": [90, 45, 30]}
                ],
                "effector_role": "tip",
                "effector_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
                "target_id": "goal_target",
                "solver": {
                  "algorithm": "lattice:caliko",
                  "outer_passes": 8,
                  "fabrik_iterations": 16,
                  "position_tolerance": 0.01,
                  "orientation_tolerance": 0.1,
                  "max_rotation_step": 45,
                  "total_step_budget": 256
                }
              }],
              "targets": [{
                "id": "goal_target",
                "mode": "POSITION",
                "source_kind": "BONE",
                "source_role": "goal",
                "source_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
                "mask": {"px": true, "py": true, "pz": true, "rx": false, "ry": false, "rz": false},
                "weights": {"position": 1, "orientation": 0}
              }],
              "diamonds": []
            }
            """;
}
