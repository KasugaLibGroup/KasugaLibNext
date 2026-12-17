package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/** BONE target constant_channels: per-axis position source, whole-unit orientation source, goal-parent frame. */
class IkConstantChannelsRuntimeTest {

    private record GoalRig(Skeleton skeleton, Map<String, Bone> bindings, DlsFixtures.SixRig six, Bone parent,
            Bone goal) {
    }

    private record Outcome(IkPose actual, IkSolveResult result) {
    }

    private static GoalRig rigWithGoal(Matrix4f skeletonTransform) {
        return rigWithGoal(skeletonTransform, null);
    }

    private static GoalRig rigWithRootGoal(Matrix4f skeletonTransform) {
        DlsFixtures.SixRig six = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, skeletonTransform);
        Map<String, Bone> bindings = new LinkedHashMap<>(six.bindings());
        bindings.put("goal", six.rig());
        return new GoalRig(six.skeleton(), bindings, six, null, six.rig());
    }

    private static GoalRig rigWithGoal(Matrix4f skeletonTransform, Transform goalParentLocal) {
        DlsFixtures.SixRig six = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, skeletonTransform);
        Bone rig = six.rig();
        List<Bone> bones = new ArrayList<>(List.of(six.skeleton().getBones()));
        Bone parent;
        if (goalParentLocal == null) {
            parent = rig;
        } else {
            parent = new Bone("goal_parent", goalParentLocal.copy(), null);
            RuntimeIkFixtures.attach(rig, parent);
            bones.add(parent);
        }
        Bone goal = RuntimeIkFixtures.bone("goal", 0f, 0f, 0f);
        RuntimeIkFixtures.attach(parent, goal);
        bones.add(goal);
        Skeleton skeleton = new Skeleton(bones.toArray(new Bone[0]), rig, new Anchor[0], null,
                new Transform().set(skeletonTransform));
        Map<String, Bone> bindings = new LinkedHashMap<>(six.bindings());
        bindings.put("goal", goal);
        return new GoalRig(skeleton, bindings, six, parent, goal);
    }

    private static IkAssetDefinition asset(IkTaskMask constantChannels, IkPose constantPose, IkTaskMask mask) {
        return asset(constantChannels, constantPose, mask, null);
    }

    private static IkAssetDefinition asset(IkTaskMask constantChannels, IkPose constantPose, IkTaskMask mask,
            IkPose sourceOffset) {
        List<JointDefinition> joints = DlsFixtures.sixJoints();
        List<String> roles = new ArrayList<>();
        for (JointDefinition joint : joints) {
            roles.add(joint.role());
        }
        roles.add("tip");
        roles.add("goal");
        ChainDefinition chain = new ChainDefinition("arm", joints.get(0).role(), joints, "tip",
                DlsFixtures.NONZERO_OFFSET, null, "goalTarget", DlsFixtures.defaultDls(), null, null);
        TargetDefinition target = new TargetDefinition("goalTarget", TargetMode.POSE, SourceKind.BONE,
                "goal", sourceOffset, constantPose, null, mask, null, constantChannels);
        return new IkAssetDefinition(1, roles, List.of(chain), List.of(target), List.of());
    }

    private static Outcome solve(GoalRig rig, IkAssetDefinition asset, Transform goalLocal) {
        IkBindResult bound = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        BoundIkRig boundRig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        pose.setBaseLocal(rig.goal(), goalLocal);
        try (IkRuntime runtime = IkRuntime.create(boundRig, IkSolverRegistry.defaults())) {
            IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();
            IkPose actual = DlsPoseAssertions.effectorPose(pose, rig.six().tip(), DlsFixtures.NONZERO_OFFSET);
            return new Outcome(actual, result);
        }
    }

    private static Transform localPose(float x, float y, float z, Quaternionf rotation) {
        return new Transform().set(new Matrix4f().translation(x, y, z).rotate(rotation));
    }

    private static Transform poseTransform(IkPose pose) {
        return new Transform().set(new Matrix4f().translation(pose.position()).rotate(pose.orientation()));
    }

    private static IkPose poseOf(Transform transform) {
        return new IkPose(transform.getPosition(), transform.getRotation());
    }

    private static IkPose apply(Transform left, IkPose right) {
        return poseOf(left.copy().mul(poseTransform(right)));
    }

    private static void assertNear(Vector3f expected, Vector3f actual, float tolerance) {
        assertEquals(0f, expected.distance(actual), tolerance,
                () -> "expected " + expected + " but was " + actual);
    }

    private static void assertPoseNear(IkPose expected, IkPose actual, float tolerance) {
        assertNear(expected.position(), actual.position(), tolerance);
        assertTrue(DlsPoseAssertions.orientationResidual(expected, actual) <= tolerance,
                () -> "expected orientation " + expected.orientation() + " but was " + actual.orientation());
    }

    @Test
    void constantAxesAndOrientationHoldWhileFollowingAxisTracksGoal() {
        GoalRig rig = rigWithGoal(new Matrix4f());
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkTaskMask channels = new IkTaskMask(true, false, true, true, true, true);
        IkAssetDefinition fullMaskAsset = asset(channels, known, null);

        // Goal moves in X/Z and rotates; target must stay at known pose because X/Z and orientation are constant.
        Outcome held = solve(rig, fullMaskAsset, localPose(known.position().x + 2f, known.position().y,
                known.position().z - 2f, new Quaternionf().rotationY(0.9f)));
        assertEquals(IkSolveStatus.SATISFIED, held.result().status(), String.valueOf(held.result().diagnostics()));
        assertNear(known.position(), held.actual().position(), 1.0e-3f);
        assertTrue(DlsPoseAssertions.orientationResidual(known, held.actual()) <= 1.0e-3);

        // Goal moves in Y: the following axis tracks it while orientation stays constant.
        // X/Z remain pinned to constant_channels but are masked out so the 4 active rows stay reachable.
        IkTaskMask followMask = new IkTaskMask(false, true, false, true, true, true);
        float shiftedY = known.position().y + 0.12f;
        Outcome followed = solve(rig, asset(channels, known, followMask),
                localPose(known.position().x + 1f, shiftedY,
                        known.position().z - 1f, new Quaternionf().rotationX(0.5f)));
        assertEquals(IkSolveStatus.SATISFIED, followed.result().status(),
                "actual=" + followed.actual().position() + " orientRes=" + DlsPoseAssertions.orientationResidual(known, followed.actual()) + " result=" + followed.result());
        assertEquals(shiftedY, followed.actual().position().y, 1.0e-3f);
        assertTrue(DlsPoseAssertions.orientationResidual(known, followed.actual()) <= 1.0e-3);
    }

    @Test
    void plainBoneTargetFollowsGoalX() {
        GoalRig rig = rigWithGoal(new Matrix4f());
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkTaskMask xOnly = new IkTaskMask(true, false, false, false, false, false);
        IkAssetDefinition xAsset = asset(null, null, xOnly);

        Outcome base = solve(rig, xAsset, localPose(known.position().x, known.position().y,
                known.position().z, known.orientation()));
        assertEquals(IkSolveStatus.SATISFIED, base.result().status(), String.valueOf(base.result().diagnostics()));
        assertEquals(known.position().x, base.actual().position().x, 1.0e-3f);

        float shiftedX = known.position().x + 0.15f;
        Outcome moved = solve(rig, xAsset, localPose(shiftedX, known.position().y,
                known.position().z, known.orientation()));
        assertEquals(IkSolveStatus.SATISFIED, moved.result().status(), String.valueOf(moved.result().diagnostics()));
        assertEquals(shiftedX, moved.actual().position().x, 1.0e-3f);
    }

    @Test
    void constantPoseUsesGoalParentFrame() {
        Vector3f rootTranslation = new Vector3f(0.3f, -0.2f, 0.25f);
        Matrix4f rootTransform = new Matrix4f().translation(rootTranslation);
        Transform parentLocal = localPose(0.4f, 0.25f, -0.15f, new Quaternionf().rotationZ(0.6f));
        GoalRig rig = rigWithGoal(rootTransform, parentLocal);
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        // Solve-space target reachable when the whole rig is placed by rootTransform.
        IkPose expected = new IkPose(known.position().add(rootTranslation), known.orientation());
        Transform parentFrame = new Transform().set(rootTransform).mul(parentLocal);
        // constant_pose is authored in the goal bone's parent frame, not absolute or rig-root space.
        IkPose constantPose = poseOf(parentFrame.copy().invert().mul(poseTransform(expected)));

        Outcome outcome = solve(rig,
                asset(new IkTaskMask(true, true, true, true, true, true), constantPose, null),
                localPose(known.position().x + 2f, known.position().y, known.position().z - 2f,
                        new Quaternionf().rotationY(0.9f)));
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertPoseNear(expected, outcome.actual(), 1.0e-3f);

        // Neither absolute coordinates (constantPose) nor the old rig-root-frame result match.
        assertTrue(outcome.actual().position().distance(constantPose.position()) > 1.0e-2f);
        Transform rigRootResult = new Transform().set(rootTransform).mul(poseTransform(constantPose));
        assertTrue(outcome.actual().position().distance(rigRootResult.getPosition()) > 1.0e-2f);
        assertTrue(DlsPoseAssertions.orientationResidual(constantPose, outcome.actual()) > 1.0e-2);
        assertTrue(DlsPoseAssertions.orientationResidual(poseOf(rigRootResult), outcome.actual()) > 1.0e-2);
    }

    @Test
    void constantPoseFollowsGoalParentWhenParentMoves() {
        Transform parentLocal = localPose(0.4f, 0.25f, -0.15f, new Quaternionf().rotationZ(0.6f));
        GoalRig firstRig = rigWithGoal(new Matrix4f(), parentLocal);
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        IkPose constantPose = poseOf(parentLocal.copy().invert().mul(poseTransform(known)));
        IkAssetDefinition asset = asset(new IkTaskMask(true, true, true, true, true, true), constantPose, null);
        Transform ignoredGoalLocal = localPose(1f, 2f, 3f, new Quaternionf().rotationY(0.7f));

        Outcome first = solve(firstRig, asset, ignoredGoalLocal);
        assertEquals(IkSolveStatus.SATISFIED, first.result().status(),
                String.valueOf(first.result().diagnostics()));
        assertPoseNear(known, first.actual(), 1.0e-3f);

        Transform delta = localPose(0.03f, 0.02f, -0.02f, new Quaternionf().rotationY(0.04f));
        GoalRig movedRig = rigWithGoal(new Matrix4f(), delta.copy().mul(parentLocal));
        Outcome moved = solve(movedRig, asset, ignoredGoalLocal);
        assertEquals(IkSolveStatus.SATISFIED, moved.result().status(),
                String.valueOf(moved.result().diagnostics()));
        // Constant channels follow the parent's rigid motion; absolute coordinates would stay at constantPose.
        assertPoseNear(apply(delta, known), moved.actual(), 1.0e-3f);
        assertTrue(moved.actual().position().distance(constantPose.position()) > 1.0e-2f);
    }

    @Test
    void constantPoseCapturesFollowPoseWithoutChannelSwitchJump() {
        Matrix4f rootTransform = new Matrix4f().translation(0.15f, -0.1f, 0.2f);
        Transform parentLocal = localPose(0.3f, 0.2f, -0.1f, new Quaternionf().rotationY(0.5f));
        GoalRig rig = rigWithGoal(rootTransform, parentLocal);
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Transform parentFrame = new Transform().set(rootTransform).mul(parentLocal);
        Transform goalLocal = parentFrame.copy().invert().mul(poseTransform(known));
        IkPose sourceOffset = DlsFixtures.NONZERO_OFFSET;

        Outcome plain = solve(rig, asset(null, null, null, sourceOffset), goalLocal);
        assertEquals(IkSolveStatus.SATISFIED, plain.result().status(),
                String.valueOf(plain.result().diagnostics()));
        IkPose follow = plain.actual();

        // constant_pose = inverse(goalParentFrame) * (goalPose * source_offset) captures the follow pose.
        IkPose constantPose = poseOf(parentFrame.copy().invert().mul(poseTransform(follow)));
        IkTaskMask[] variants = {
                new IkTaskMask(true, true, true, true, true, true),
                new IkTaskMask(true, false, false, true, true, true),
                new IkTaskMask(false, true, true, false, false, false),
                new IkTaskMask(false, false, false, true, true, true)
        };
        for (IkTaskMask channels : variants) {
            Outcome outcome = solve(rig, asset(channels, constantPose, null, sourceOffset), goalLocal);
            assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                    String.valueOf(outcome.result().diagnostics()));
            // Capture equivalence: switching any channel selection does not move the target.
            assertPoseNear(follow, outcome.actual(), 1.0e-3f);
        }
    }

    @Test
    void rootGoalUsesReconstructedRootParentFrame() {
        Matrix4f rootTransform = new Matrix4f().translation(0.2f, -0.15f, 0.1f);
        GoalRig rig = rigWithRootGoal(rootTransform);
        // The target bone is the skeleton root; its current local pose differs from the static bind local.
        Transform rootLocal = localPose(0.25f, -0.1f, 0.15f, new Quaternionf().rotationZ(0.4f));
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        Transform rootFrame = new Transform().set(rootTransform);
        IkPose expected = apply(rootFrame.copy().mul(rootLocal), known);
        IkPose constantPose = poseOf(rootFrame.copy().invert().mul(poseTransform(expected)));

        Outcome outcome = solve(rig,
                asset(new IkTaskMask(true, true, true, true, true, true), constantPose, null), rootLocal);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertPoseNear(expected, outcome.actual(), 1.0e-3f);

        // Using static rigToSolve (preAbsolute[root] * inverse(bindLocal[root])) would double-apply rootLocal.
        Transform staticRigRoot = rootFrame.copy().mul(rootLocal);
        Transform staticResult = staticRigRoot.mul(poseTransform(constantPose));
        assertTrue(outcome.actual().position().distance(staticResult.getPosition()) > 1.0e-2f
                || DlsPoseAssertions.orientationResidual(poseOf(staticResult), outcome.actual()) > 1.0e-2);
    }

    @Test
    void topLevelGoalUsesParentFrameUnderRootTransform() {
        Matrix4f rootTransform = new Matrix4f().translation(0.2f, -0.15f, 0.1f)
                .rotate(new Quaternionf().rotationY(0.35f));
        GoalRig rig = rigWithGoal(rootTransform);
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        // The top-level goal's parent is the synthetic root bone, whose absolute frame is rootTransform.
        IkPose expected = apply(new Transform().set(rootTransform), known);

        Outcome outcome = solve(rig,
                asset(new IkTaskMask(true, true, true, true, true, true), known, null),
                localPose(1f, 2f, 3f, new Quaternionf().rotationY(0.9f)));
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        assertPoseNear(expected, outcome.actual(), 1.0e-3f);
    }
}
