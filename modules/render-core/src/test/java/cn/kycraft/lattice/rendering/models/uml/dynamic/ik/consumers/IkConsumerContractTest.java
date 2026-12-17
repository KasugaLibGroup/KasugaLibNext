package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.consumers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ModelInstancePoseSink;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkLegacyChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkLegacyDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkLegacyLink;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkLegacyRigBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.IkTargetModule;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Consumer-side contract tests for the unified IK runtime: the tick-loop target module, the FSM
 * pose sink IK channel, and the legacy-only {@code ikSolveResults()} facade. These exercise the
 * public facade paths a host actually uses, on top of a rig mounted through
 * {@link IkLegacyRigBuilder} / {@link IkRigBinder}.
 */
@SuppressWarnings("deprecation") // ikSolveResults() is the legacy facade this test pins down
class IkConsumerContractTest {

    private static final Vector3f AUTHORED_TIP = new Vector3f(1f, 0f, 0f);

    @Test
    void preIkTargetModuleFeedsTheSameTickIkSolveAndClearsWhenDisabled() {
        Fixture fixture = fixture(true, "controller");
        try (ModelInstance instance = ModelInstance.forSimulation(model(fixture.skeleton), null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            // A legacy chain without an explicit target still solves to its controller (the authored
            // PMX default), so the observable "no external target" pose is (0, 1, 0), not the tip's
            // authored local position.
            assertNear(new Vector3f(0f, 1f, 0f), tip(pose, fixture), "controller default before any input");

            IkTargetModule hand = new IkTargetModule("controller", new Vector3f(0f, -1f, 0f));
            instance.getTickLoop().addPreIk("legacy-hand", hand);
            instance.updateImmediate();

            assertNear(new Vector3f(0f, -1f, 0f), tip(pose, fixture), 1e-6f, "frame target solved");
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("controller").status());
            assertEquals(Set.of("controller"), pose.ikSolveResults().keySet(),
                    "legacy facade publishes only legacy-profile chains");

            hand.setEnabled(false);
            instance.updateImmediate();
            assertNear(new Vector3f(0f, 1f, 0f), tip(pose, fixture),
                    "the transient target is cleared and the controller default returns");
        }
    }

    @Test
    void poseSinkIkEnabledTogglesChainToAuthoredPoseAndClearRestoresDefault() {
        Fixture fixture = fixture(true, "controller");
        try (ModelInstance instance = ModelInstance.forSimulation(model(fixture.skeleton), null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            ModelInstancePoseSink sink = new ModelInstancePoseSink(instance);
            assertTrue(pose.setIkTarget("controller", new Vector3f(0f, -1f, 0f), 1f));

            sink.applyPose(new Pose.Builder().ikEnabled("controller", false).build());
            instance.updateImmediate();
            assertEquals(IkSolveStatus.DISABLED, pose.ikResults().get("controller").status());
            assertNear(AUTHORED_TIP, tip(pose, fixture), "disabled chain keeps its authored pose");

            sink.applyPose(new Pose.Builder().ikEnabled("controller", true).build());
            instance.updateImmediate();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("controller").status());
            assertNear(new Vector3f(0f, -1f, 0f), tip(pose, fixture), 1e-6f, "re-enabled chain solves again");

            sink.applyPose(Pose.empty());
            instance.updateImmediate();
            assertTrue(pose.isIkEnabled("controller"), "clearing the pose channel restores default enabled");
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("controller").status());
            assertNear(new Vector3f(0f, -1f, 0f), tip(pose, fixture), 1e-6f, "default-enabled chain still solves");
        }
    }

    @Test
    void legacyAndDlsChainsCoexistWithoutCrossingInputs() {
        Fixture fixture = fixture(true, "controller");
        try (ModelInstance instance = ModelInstance.forSimulation(model(fixture.skeleton), null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            assertEquals(Set.of("controller", "arm"), pose.ikResults().keySet());
            assertEquals(Set.of("controller"), pose.ikSolveResults().keySet());

            IkTargetModule legacy = new IkTargetModule("controller", new Vector3f(0f, -1f, 0f));
            IkTargetModule dls = new IkTargetModule("arm", new Vector3f(0f, 0f, 1f));
            instance.getTickLoop().addPreIk("legacy-hand", legacy);
            instance.getTickLoop().addPreIk("dls-hand", dls);
            instance.updateImmediate();

            assertNear(new Vector3f(0f, -1f, 0f), tip(pose, fixture), 1e-6f, "legacy chain did not reach its target");
            assertNear(new Vector3f(0f, 0f, 1f), pose.getAbsoluteTransforms().get(fixture.armTip).getPosition(),
                    1e-4f, "DLS chain did not reach its target");

            legacy.setTarget(new Vector3f(0f, 0f, -1f));
            instance.updateImmediate();
            assertNear(new Vector3f(0f, 0f, -1f), tip(pose, fixture), 1e-6f, "legacy target moved");
            assertNear(new Vector3f(0f, 0f, 1f), pose.getAbsoluteTransforms().get(fixture.armTip).getPosition(),
                    1e-4f, "DLS solve must not follow the legacy input");

            assertTrue(pose.setIkEnabled("arm", false));
            instance.updateImmediate();
            assertEquals(IkSolveStatus.DISABLED, pose.ikResults().get("arm").status());
            assertNear(AUTHORED_TIP, pose.getAbsoluteTransforms().get(fixture.armTip).getPosition(),
                    "disabled DLS chain returns to its authored pose");
            assertNear(new Vector3f(0f, 0f, -1f), tip(pose, fixture), 1e-6f, "legacy chain keeps solving");
        }
    }

    @Test
    void targetModuleResolvesTheEffectiveChainIdNotTheControllerBoneName() {
        Fixture fixture = fixture(true, "hand");
        try (ModelInstance instance = ModelInstance.forSimulation(model(fixture.skeleton), null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();

            IkTargetModule byBoneName = new IkTargetModule("controller", new Vector3f(0f, -1f, 0f));
            instance.getTickLoop().addPreIk("by-bone-name", byBoneName);
            instance.updateImmediate();
            assertNear(new Vector3f(0f, 1f, 0f), tip(pose, fixture),
                    "a controller bone name that is not a chain id publishes nothing");

            IkTargetModule byChainId = new IkTargetModule("hand", new Vector3f(0f, -1f, 0f));
            instance.getTickLoop().addPreIk("by-chain-id", byChainId);
            instance.updateImmediate();
            assertNear(new Vector3f(0f, -1f, 0f), tip(pose, fixture), 1e-6f, "chain id resolves the target");
        }
    }

    private static Vector3f tip(SkeletonInstance pose, Fixture fixture) {
        return new Vector3f(pose.getAbsoluteTransforms().get(fixture.legacyTip).getPosition());
    }

    private static void assertNear(Vector3f expected, Vector3f actual, String message) {
        assertNear(expected, actual, 1e-6f, message);
    }

    private static void assertNear(Vector3f expected, Vector3f actual, float tolerance, String message) {
        assertTrue(expected.distance(actual) < tolerance,
                message + ": expected " + expected + " but was " + actual);
    }

    private record Fixture(Skeleton skeleton, Bone legacyTip, Bone armTip) {}

    /**
     * One legacy chain plus, when {@code withDls}, one data-authored DLS chain. Both share the root
     * but use disjoint bones, so a crossing input would show up as a moved tip.
     */
    private static Fixture fixture(boolean withDls, String legacyChainId) {
        Bone root = bone("root", 0f, 0f, 0f);
        Bone controller = bone("controller", 0f, 1f, 0f);
        Bone legacyLink = bone("legacy-link", 0f, 0f, 0f);
        Bone legacyTip = bone("legacy-tip", 1f, 0f, 0f);
        connect(root, controller, legacyLink);
        connect(legacyLink, legacyTip);

        List<Bone> bones = new ArrayList<>(List.of(root, controller, legacyLink, legacyTip));
        if (withDls) {
            Bone armBase = bone("arm-base", 0f, 0f, 0f);
            Bone armTip = bone("arm-tip", 1f, 0f, 0f);
            Bone armGoal = bone("arm-goal", 1f, 0f, 0f);
            connect(root, armBase, armGoal);
            connect(armBase, armTip);
            bones.addAll(List.of(armBase, armTip, armGoal));
        }

        Skeleton skeleton = new Skeleton(bones.toArray(Bone[]::new), root, new Anchor[0], null, new Transform());
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain(legacyChainId, controller, legacyTip,
                        List.of(new IkLegacyLink(legacyLink))))));

        Bone armTip = null;
        if (withDls) {
            armTip = skeleton.getBoneMap().get("arm-tip");
            var bound = IkRigBinder.bind(dlsAsset(), skeleton, Map.of(
                    "base", skeleton.getBoneMap().get("arm-base"),
                    "tip", armTip,
                    "goal", skeleton.getBoneMap().get("arm-goal")));
            assertTrue(bound.isSuccess(), bound.diagnostics().toString());
            skeleton.addIkRig(bound.rig().orElseThrow());
        }
        return new Fixture(skeleton, legacyTip, armTip);
    }

    private static IkAssetDefinition dlsAsset() {
        var free = new JointDefinition("base", JointType.FREE_ROTATION, null, null, null, null,
                0, 0, null, null, 0, null, null);
        var chain = new ChainDefinition("arm", "base", List.of(free), "tip", null, null,
                "armTarget", null, null, null);
        var target = new TargetDefinition("armTarget", TargetMode.POSITION, SourceKind.BONE, "goal",
                null, null, null, null, null, null);
        return new IkAssetDefinition(1, List.of("base", "tip", "goal"), List.of(chain), List.of(target), List.of());
    }

    private static Bone bone(String name, float x, float y, float z) {
        return new Bone(name, new Transform().translate(x, y, z), null);
    }

    private static void connect(Bone parent, Bone... children) {
        Bone[] current = parent.getChildren();
        int offset = current == null ? 0 : current.length;
        Bone[] updated = current == null
                ? new Bone[children.length]
                : Arrays.copyOf(current, current.length + children.length);
        System.arraycopy(children, 0, updated, offset, children.length);
        parent.setChildren(updated);
        for (Bone child : children) child.setParent(parent);
    }

    private static Model model(Skeleton skeleton) {
        return new Model(new Vertex[0], new Mesh[0], skeleton.getBones(), skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
    }
}
