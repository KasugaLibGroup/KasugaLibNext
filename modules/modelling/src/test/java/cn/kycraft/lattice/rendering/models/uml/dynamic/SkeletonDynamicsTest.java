package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonDynamicsBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.SkeletonRagdoll;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.*;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkeletonDynamicsTest {
    @Test
    void childCompositionPreservesBindAndLocalNormalOrder() {
        Bone root = bone("root", 3, 1, 2);
        Bone child = bone("child", 0, 2, 1);
        connect(root, child);
        root.getTransform().rotate(10, 15, 20, true).scale(2, 3, 1);
        child.getTransform().rotate(30, 0, 5, true);
        Skeleton skeleton = new Skeleton(new Bone[]{root, child}, root,
                new Anchor[0], null, new Transform());
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        SkeletonInstance pose = instance.getSkeletonInstance();
        Transform local = new Transform().scale(-1, 2, 1).translate(2, 0, 3);
        pose.transform(child, local);
        pose.updateTransform();
        Transform expected = root.getTransform().copy().mul(child.getTransform()).mul(local);
        Transform actual = pose.getAbsoluteTransforms().get(child);
        assertEquals(expected.transform(), actual.transform());
        assertEquals(expected.normal(), actual.normal());
    }

    @Test
    void boneEditsUseTheRegisteredObjectAndPreserveAliases() {
        ModelInstance instance = ModelInstanceFixture.minimal();
        SkeletonInstance pose = instance.getSkeletonInstance();
        Skeleton skeleton = pose.getSkeleton();
        Bone root = skeleton.getRoot();
        Bone other = bone(root.getName(), 0, 0, 0);
        Vector3f step = new Vector3f(1, 0, 0);
        assertFalse(pose.offset(other, step));
        assertFalse(pose.offset((Bone) null, step));
        assertFalse(pose.offset("unknown", step));
        assertTrue(pose.offset(root, step));
        Transform local = pose.getTransforms().get(root);
        assertTrue(pose.offset(root.getName(), step));
        assertSame(local, pose.getTransforms().get(root));
        assertEquals(2f, local.transform().m30());

        skeleton.getBoneMap().put("alias", root);
        skeleton.getBoneMap().put(root.getName(), other);
        assertTrue(pose.offset(root, step));
        assertTrue(pose.offset("alias", step));
        assertEquals(4f, local.transform().m30());
        skeleton.getBoneMap().remove("alias");
        assertFalse(pose.reset(root));
        assertSame(local, pose.getTransforms().get(root));
    }

    @Test
    void morphUpdatesReachDescendantsAndAreConsumedByFullRefreshes() {
        Bone root = bone("root", 0, 0, 0);
        Bone child = bone("child", 0, 0, 0);
        Bone tip = bone("tip", 0, 0, 0);
        connect(root, child);
        connect(child, tip);
        Skeleton skeleton = new Skeleton(new Bone[]{root, child, tip}, root,
                new Anchor[0], null, new Transform());
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        SkeletonInstance pose = instance.getSkeletonInstance();
        pose.updateTransform();
        instance.getMorph().getLastUpdatedBones().set(1);
        pose.updateTransform();
        assertEquals(Set.of(child, tip), pose.getLastDirtyBones());
        assertFalse(pose.isMorphUpdated());
        instance.getMorph().getLastUpdatedBones().set(2);
        pose.setShouldUpdate(true);
        pose.updateTransform();
        assertTrue(pose.getLastDirtyBones().isEmpty());
        assertFalse(pose.isMorphUpdated());
    }

    @Test
    void assemblyReusesSharedIkAndPreservesAClothingSuppliedDiamond() {
        Skeleton body = diamond(false, false), cloth = diamond(false, true);
        var outfit = new cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyBuilder("body", model(body), 0)
                .part("cloth", model(cloth), 0, part -> part.matchBodyBones(true)).assemble();
        var output = outfit.model().getSkeleton().getIkRig();
        assertEquals(2, output.chains().size());
        assertEquals(1, output.definition().diamonds().size());
        assertEquals("cloth/diamond", output.definition().diamonds().getFirst().id());
        assertEquals("a", outfit.part("cloth").ikName("a"));
        assertEquals("b", outfit.part("cloth").ikName("b"));
        ModelInstance instance = new ModelInstance(outfit.model(), null, null, null, null, null);
        instance.updateImmediate();
        assertTrue(instance.getSkeletonInstance().ikSolveResults().get("cloth/diamond").satisfied());
        assertEquals(0, position(instance, outfit.model().getSkeleton().getBoneMap().get("a-tip"))
                .distance(position(instance, outfit.model().getSkeleton().getBoneMap().get("b-tip"))), 1e-4f);
    }

    @Test
    void assemblyDeduplicatesIdenticalDiamondsEvenWithReversedBranches() {
        Skeleton body = diamond(false), cloth = diamond(false, false);
        mountDiamond(cloth, "reversed", "b", "a", 8, 1e-4f);
        var outfit = new cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyBuilder("body", model(body), 0)
                .part("cloth", model(cloth), 0).assemble();
        var output = outfit.model().getSkeleton().getIkRig();
        assertEquals(2, output.chains().size());
        assertEquals(1, output.definition().diamonds().size());
        assertEquals("diamond", output.definition().diamonds().getFirst().id());
    }

    @Test
    void assemblyRejectsConflictingDiamondIterationsAndToleranceOnTheSamePair() {
        for (boolean changeIterations : List.of(true, false)) {
            Skeleton body = diamond(false), cloth = diamond(false, false);
            mountDiamond(cloth, "conflict", "b", "a", changeIterations ? 9 : 8,
                    changeIterations ? 1e-4f : 2e-4f);
            var error = assertThrows(IllegalArgumentException.class, () ->
                    new cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyBuilder("body", model(body), 0)
                            .part("cloth", model(cloth), 0).assemble());
            assertTrue(error.getMessage().contains("conflicting diamond constraints"), error.getMessage());
            assertTrue(error.getMessage().contains("cloth/conflict"), error.getMessage());
            assertTrue(error.getMessage().contains("iterations=") && error.getMessage().contains("tolerance="),
                    error.getMessage());
        }
    }

    @Test
    void assemblyComparesLegacyLimitArraysByValueAndKeepsDifferentLimits() {
        for (boolean sameLimits : List.of(true, false)) {
            Skeleton body = diamond(true, false), cloth = diamond(sameLimits, false);
            var outfit = new cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyBuilder("body", model(body), 0)
                    .part("cloth", model(cloth), 0).assemble();
            assertEquals(sameLimits ? 2 : 4, outfit.model().getSkeleton().getIkRig().chains().size());
            assertEquals(sameLimits ? "a" : "cloth/a", outfit.part("cloth").ikName("a"));
        }
    }

    @Test
    void plainBonesInheritCurrentPoseAcrossBranchesWithoutTraversalOrderDependence() {
        Bone root = bone("root", 0, 0, 0), source = bone("source", 0, 0, 0);
        Bone follower = bone("follower", 0, 0, 0), tip = bone("tip", 1, 0, 0);
        connect(root, follower, source); connect(follower, tip); // Follower precedes its source.
        Skeleton skeleton = new Skeleton(new Bone[]{root, follower, source, tip}, root,
                new Anchor[0], null, new Transform());
        Vector3f axis = new Vector3f(1, 0, 0);
        new SkeletonDynamicsBuilder(skeleton).pose(new BonePoseConstraint(follower,
                new TransformInheritance(source, 0.5f, true, true), axis)).attach();
        axis.set(0, 0, 1); // Definitions copy mutable authoring inputs.
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        instance.getSkeletonInstance().transform(source,
                new Transform().translate(4, 0, 0).mul(new Quaternionf().rotateX(1)));
        instance.updateImmediate();
        assertEquals(2, position(instance, follower).x, 1e-5);
        assertEquals(0.5f, instance.getSkeletonInstance().getEvaluatedTransforms().get(follower)
                .getRotation().angle(), 1e-5);
        assertTrue(instance.getSkeletonInstance().isLastFullUpdate());
        instance.getSkeletonInstance().transform(source, new Transform().translate(8, 0, 0));
        instance.updateImmediate();
        assertEquals(4, position(instance, follower).x, 1e-5);
        assertEquals(5, position(instance, tip).x, 1e-5);
    }

    @Test
    void inheritanceRejectsCyclesAndForeignReferencesAndFixedAxisHandlesHalfTurn() {
        Bone root = bone("root", 0, 0, 0), child = bone("child", 1, 0, 0);
        connect(root, child);
        Skeleton skeleton = new Skeleton(new Bone[]{root, child}, root, new Anchor[0], null, new Transform());
        assertThrows(IllegalArgumentException.class, () -> new SkeletonDynamicsBuilder(skeleton)
                .pose(new BonePoseConstraint(child, new TransformInheritance(bone("foreign", 0, 0, 0),
                        1, true, false), null)).build());
        assertThrows(IllegalArgumentException.class, () -> new SkeletonDynamicsBuilder(skeleton)
                .pose(new BonePoseConstraint(root, new TransformInheritance(child, 1, true, false), null))
                .pose(new BonePoseConstraint(child, new TransformInheritance(root, 1, true, false), null)).build());
        new SkeletonDynamicsBuilder(skeleton).pose(new BonePoseConstraint(child, null, new Vector3f(1, 0, 0))).attach();
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        instance.getSkeletonInstance().transform(child, new Transform().mul(new Quaternionf().rotateY((float) Math.PI)));
        instance.updateImmediate();
        assertTrue(instance.getSkeletonInstance().getEvaluatedTransforms().get(child).transform().isFinite());
        assertEquals(0, instance.getSkeletonInstance().getEvaluatedTransforms().get(child).getRotation().angle(), 1e-5);
    }

    @Test
    void alreadySatisfiedPmxStyleKneeKeepsTheNeutralPose() {
        Bone root = bone("root", 0, 0, 0), base = bone("base", 0, 0, 0);
        Bone knee = bone("knee", 0.01f, -0.46f, 0.03f), tip = bone("tip", 0.004f, -0.56f, 0.065f);
        Bone target = bone("target", 0.014f, -1.02f, 0.095f);
        connect(root, base, target); connect(base, knee); connect(knee, tip);
        Skeleton skeleton = new Skeleton(new Bone[]{root, base, knee, tip, target}, root,
                new Anchor[0], null, new Transform());
        IkLegacyRotationLimit limit = new IkLegacyRotationLimit(new Vector3f(-(float) Math.PI, 0, 0),
                new Vector3f(-0.0001f, 0, 0));
        IkLegacyHinge hinge = new IkLegacyHinge(new Vector3f(1, 0, 0), new Vector3f(0, -0.56f, 0.065f).normalize(),
                -(float) Math.PI, -0.0001f);
        new SkeletonDynamicsBuilder(skeleton).attach();
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain("leg", target, tip,
                        List.of(new IkLegacyLink(base), new IkLegacyLink(knee, limit, hinge))))));
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        instance.updateImmediate();
        assertEquals(0, position(instance, tip).distance(new Vector3f(0.014f, -1.02f, 0.095f)), 1e-6f);
        assertTrue(instance.getSkeletonInstance().getIkTransforms().isEmpty(),
                "an already satisfied target must not acquire another knee bend solution");
    }

    @Test
    void plainSkeletonSolvesTargetsUnderRotatedAndScaledRoot() {
        Rig rig = arm(null, null);
        Model model = model(rig.skeleton);
        Transform root = new Transform().translate(4, 2, 3).mul(new Quaternionf().rotationY(0.7f)).scale(2, 2, 2);
        ModelInstance instance = new ModelInstance(model, root, null, null, null, null);
        Vector3f target = root.copy().apply(new Vector3f(0, 1, 0));
        assertTrue(instance.getSkeletonInstance().setIkTarget("arm", target, 1f));
        instance.updateImmediate();
        assertEquals(0, position(instance, rig.tip).distance(target), 1e-4f);
        assertTrue(instance.getSkeletonInstance().ikSolveResults().get("arm").satisfied());
    }

    @Test
    void calikoRotorStopsAtConeAndReportsUnreachableTarget() {
        Rig rig = arm(new IkLegacyRotor((float) Math.toRadians(30)), null);
        ModelInstance instance = new ModelInstance(model(rig.skeleton), null, null, null, null, null);
        instance.getSkeletonInstance().setIkTarget("arm", new Vector3f(0, 1, 0), 1f);
        instance.updateImmediate();
        Vector3f tip = position(instance, rig.tip);
        assertEquals((float) Math.sqrt(3) / 2, tip.x, 1e-4f);
        assertEquals(0.5f, tip.y, 1e-4f);
        assertFalse(instance.getSkeletonInstance().ikSolveResults().get("arm").satisfied());
    }

    @Test
    void calikoHingeHonorsSignedRangeAndInverseMapping() {
        IkLegacyHinge hinge = new IkLegacyHinge(new Vector3f(0, 0, 1), new Vector3f(1, 0, 0),
                -(float) Math.PI / 2, 0);
        Rig rig = arm(hinge, null);
        ModelInstance instance = new ModelInstance(model(rig.skeleton), null, null, null, null, null);
        Vector3f goal = new Vector3f(1, -1, 0).normalize();
        instance.getSkeletonInstance().setIkTarget("arm", goal, 1f);
        instance.updateImmediate();
        assertEquals(0, position(instance, rig.tip).distance(goal), 1e-4f);
        instance.getSkeletonInstance().setIkTarget("arm", new Vector3f(0, 1, 0), 1f);
        instance.updateImmediate();
        assertEquals(0, position(instance, rig.tip).distance(new Vector3f(1, 0, 0)), 1e-4f);
        assertFalse(instance.getSkeletonInstance().ikSolveResults().get("arm").satisfied());
    }

    @Test
    void sharedDefinitionsKeepPerInstanceTargetsAndCorrectionsIndependent() {
        Rig rig = arm(null, null);
        Model model = model(rig.skeleton);
        ModelInstance first = new ModelInstance(model, null, null, null, null, null);
        ModelInstance second = new ModelInstance(model, null, null, null, null, null);
        first.getSkeletonInstance().setIkTarget("arm", new Vector3f(0, 1, 0), 1f);
        first.updateImmediate(); second.updateImmediate();
        assertEquals(0, position(first, rig.tip).distance(new Vector3f(0, 1, 0)), 1e-4f);
        assertEquals(0, position(second, rig.tip).distance(new Vector3f(1, 0, 0)), 1e-4f);
        assertEquals(0, rig.tip.getTransform().getPosition().distance(new Vector3f(1, 0, 0)), 1e-6f);
    }

    @Test
    void diamondClosesTwoIndependentBranchesAndKeepsSegmentLengths() {
        Skeleton skeleton = diamond(false);
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        instance.updateImmediate();
        Vector3f first = position(instance, skeleton.getBoneMap().get("a-tip"));
        Vector3f second = position(instance, skeleton.getBoneMap().get("b-tip"));
        assertEquals(0, first.distance(second), 1e-4f);
        assertEquals(0, first.distance(new Vector3f(0, 2, 0)), 1e-4f);
        assertTrue(instance.getSkeletonInstance().ikSolveResults().get("diamond").satisfied());
        for (String prefix : List.of("a", "b")) {
            assertEquals(Math.sqrt(2), position(instance, skeleton.getBoneMap().get(prefix + "-mid"))
                    .distance(position(instance, skeleton.getBoneMap().get(prefix + "-base"))), 1e-4f);
            assertEquals(Math.sqrt(2), position(instance, skeleton.getBoneMap().get(prefix + "-tip"))
                    .distance(position(instance, skeleton.getBoneMap().get(prefix + "-mid"))), 1e-4f);
        }
    }

    @Test
    void impossibleDiamondReportsClosureResidualWithoutNaN() {
        Skeleton skeleton = diamond(true);
        ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
        instance.updateImmediate();
        var result = instance.getSkeletonInstance().ikSolveResults().get("diamond");
        assertFalse(result.satisfied());
        assertEquals(4f, result.residual(), 1e-4f);
        assertTrue(position(instance, skeleton.getBoneMap().get("a-tip")).isFinite());
    }

    @Test
    void externalReaderCanAttachRigAndRejectsForeignBones() {
        Rig rig = arm(null, null);
        rig.skeleton().setIkRig(null);
        new SkeletonDynamicsBuilder(rig.skeleton).read("arm", (source, builder) -> IkLegacyRigBuilder.mount(
                builder.skeleton(), new IkLegacyDefinition(List.of(
                        new IkLegacyChain(source, rig.target, rig.tip, List.of(new IkLegacyLink(rig.base()))))))).attach();
        Bone foreign = bone("foreign", 0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> IkLegacyRigBuilder.mount(rig.skeleton(),
                new IkLegacyDefinition(List.of(new IkLegacyChain("invalid", rig.target, rig.tip,
                        List.of(new IkLegacyLink(foreign)))))));
    }

    @Test
    @Tag("box3d")
    void commonRigidBodyRunsWithoutAnyFormatMetadata() {
        Rig rig = arm(null, null);
        Vector3f size = new Vector3f(0.2f), position = new Vector3f(0, 2, 0);
        RigidBody body = new RigidBody("body", "", rig.base, 0, 0, RigidBody.SPHERE,
                size, position, new Vector3f(), 1, 0, 0, 0, 0.5f, RigidBody.DYNAMIC);
        new SkeletonDynamicsBuilder(rig.skeleton).physics(List.of(body), List.of()).attach();
        size.set(50); position.zero();
        assertEquals(0.2f, body.size().x);
        body.position().zero();
        assertEquals(2f, body.position().y);
        ModelInstance instance = new ModelInstance(model(rig.skeleton), null, null, null, null, null);
        try (var ragdoll = instance.enablePhysics()) {
            assertSame(rig.base, ragdoll.bodies().getFirst().source().bone());
            ragdoll.step(1f / 30);
            assertTrue(ragdoll.bodies().getFirst().position().y < 2f);
            assertTrue(position(instance, rig.tip).isFinite());
        }
    }

    @Test
    @Tag("box3d")
    void symmetricProfileCapsulesRemainStableAcrossRegistrationOrders() {
        Bone pelvis = bone("pelvis", 0, 0, 0), left = bone("left", 1, -1, 0), right = bone("right", -1, -1, 0);
        connect(pelvis, left, right);
        Skeleton skeleton = new Skeleton(new Bone[]{pelvis, left, right}, pelvis, new Anchor[0], null, new Transform());
        List<RigidBody> bodies = List.of(pelvis, left, right).stream().map(bone ->
                new RigidBody(bone.getName(), "", bone, 0, 0, RigidBody.CAPSULE, new Vector3f(0.1f),
                        new Vector3f(), new Vector3f(), 1, 0, 0, 0, 0.5f, RigidBody.DYNAMIC)).toList();
        new SkeletonDynamicsBuilder(skeleton).physics(bodies, List.of()).attach();
        var root = new SkeletonRagdoll.Registration(0, SkeletonRagdoll.BodyRole.PELVIS);
        var leftBody = new SkeletonRagdoll.Registration(1, 0, SkeletonRagdoll.BodyRole.UPPER_LEG);
        var rightBody = new SkeletonRagdoll.Registration(2, 0, SkeletonRagdoll.BodyRole.UPPER_LEG);
        for (var profile : List.of(SkeletonRagdoll.Profile.of(root, leftBody, rightBody),
                SkeletonRagdoll.Profile.of(rightBody, leftBody, root))) {
            ModelInstance instance = new ModelInstance(model(skeleton), null, null, null, null, null);
            try (var ragdoll = instance.enablePhysics(profile)) {
                assertEquals(0, ragdoll.body(0).orElseThrow().position().distance(new Vector3f(0.5f, -0.5f, 0)), 1e-6f);
            }
        }
    }

    private record Rig(Skeleton skeleton, Bone base, Bone tip, Bone target) {}
    private static Rig arm(IkLegacyJoint joint, IkLegacyRotationLimit limit) {
        Bone root = bone("root", 0, 0, 0), base = bone("base", 0, 0, 0);
        Bone tip = bone("tip", 1, 0, 0), target = bone("target", 1, 0, 0);
        connect(root, base, target); connect(base, tip);
        Skeleton skeleton = new Skeleton(new Bone[]{root, base, tip, target}, root,
                new Anchor[0], null, new Transform());
        new SkeletonDynamicsBuilder(skeleton).attach();
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain("arm", target, tip,
                        List.of(new IkLegacyLink(base, limit, joint))))));
        return new Rig(skeleton, base, tip, target);
    }
    private static Skeleton diamond(boolean locked) { return diamond(locked, true); }
    private static void mountDiamond(Skeleton skeleton, String name, String first, String second,
                                     int iterations, float tolerance) {
        var bones = skeleton.getBoneMap();
        skeleton.setIkRig(null);
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain("a", bones.get("target"), bones.get("a-tip"),
                        List.of(new IkLegacyLink(bones.get("a-base")), new IkLegacyLink(bones.get("a-mid")))),
                new IkLegacyChain("b", bones.get("target"), bones.get("b-tip"),
                        List.of(new IkLegacyLink(bones.get("b-base")), new IkLegacyLink(bones.get("b-mid"))))),
                List.of(new IkLegacyDiamond(name, first, second, iterations, tolerance))));
    }
    private static Skeleton diamond(boolean locked, boolean closed) {
        Bone root = bone("root", 0, 0, 0), target = bone("target", 0, 2, 0);
        Bone a = bone("a-base", 0, 0, 0), am = bone("a-mid", 1, 1, 0), at = bone("a-tip", 1, -1, 0);
        Bone b = bone("b-base", 0, 0, 0), bm = bone("b-mid", -1, 1, 0), bt = bone("b-tip", -1, -1, 0);
        connect(root, a, b, target); connect(a, am); connect(am, at); connect(b, bm); connect(bm, bt);
        Skeleton skeleton = new Skeleton(new Bone[]{root, a, am, at, b, bm, bt, target}, root,
                new Anchor[0], null, new Transform());
        IkLegacyRotationLimit limit = locked ? new IkLegacyRotationLimit(new Vector3f(), new Vector3f()) : null;
        new SkeletonDynamicsBuilder(skeleton).attach();
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain("a", target, at, List.of(new IkLegacyLink(a, limit), new IkLegacyLink(am, limit))),
                new IkLegacyChain("b", target, bt, List.of(new IkLegacyLink(b, limit), new IkLegacyLink(bm, limit)))),
                closed ? List.of(new IkLegacyDiamond("diamond", "a", "b", 8, 1e-4f)) : List.of()));
        return skeleton;
    }
    private static Bone bone(String name, float x, float y, float z) {
        return new Bone(name, new Transform().translate(x, y, z), null);
    }
    private static void connect(Bone parent, Bone... children) {
        parent.setChildren(children);
        for (Bone child : children) child.setParent(parent);
    }
    private static Model model(Skeleton skeleton) {
        return new Model(new Vertex[0], new Mesh[0], skeleton.getBones(), skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
    }
    private static Vector3f position(ModelInstance instance, Bone bone) {
        return instance.getSkeletonInstance().getAbsoluteTransforms().get(bone).getPosition();
    }
}
