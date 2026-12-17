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

/** BONE target constant_channels: per-axis position source, whole-unit orientation source, absolute solve space. */
class IkConstantChannelsRuntimeTest {

    private record GoalRig(Skeleton skeleton, Map<String, Bone> bindings, DlsFixtures.SixRig six, Bone goal) {
    }

    private record Outcome(IkPose actual, IkSolveResult result) {
    }

    private static GoalRig rigWithGoal(Matrix4f skeletonTransform) {
        DlsFixtures.SixRig six = DlsFixtures.sixRig(DlsFixtures.SIX_HINGES, skeletonTransform);
        Bone rig = six.rig();
        Bone goal = RuntimeIkFixtures.bone("goal", 0f, 0f, 0f);
        RuntimeIkFixtures.attach(rig, goal);
        List<Bone> bones = new ArrayList<>(List.of(six.skeleton().getBones()));
        bones.add(goal);
        Skeleton skeleton = new Skeleton(bones.toArray(new Bone[0]), rig, new Anchor[0], null,
                new Transform().set(skeletonTransform));
        Map<String, Bone> bindings = new LinkedHashMap<>(six.bindings());
        bindings.put("goal", goal);
        return new GoalRig(skeleton, bindings, six, goal);
    }

    private static IkAssetDefinition asset(IkTaskMask constantChannels, IkPose constantPose, IkTaskMask mask) {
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
                "goal", null, constantPose, null, mask, null, constantChannels);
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
        return new Transform().translate(x, y, z).mul(rotation);
    }

    private static void assertNear(Vector3f expected, Vector3f actual, float tolerance) {
        assertEquals(0f, expected.distance(actual), tolerance,
                () -> "expected " + expected + " but was " + actual);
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
    void constantPoseIsExpressedInAbsoluteSolveSpace() {
        Vector3f rootTranslation = new Vector3f(0.25f, 0.15f, -0.12f);
        Matrix4f skeletonTransform = new Matrix4f().translation(rootTranslation);
        GoalRig rig = rigWithGoal(skeletonTransform);
        IkPose known = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
        // Authored absolute pose chosen so it is reachable from the shifted skeleton root: if it were
        // additionally transformed by rigToSolve, the target would overshoot by rootTranslation again.
        IkPose constantPose = new IkPose(known.position().add(rootTranslation), known.orientation());
        // px/pz and orientation are constant; py follows the goal bone.
        IkAssetDefinition asset = asset(new IkTaskMask(true, false, true, true, true, true), constantPose, null);
        Transform goalLocal = localPose(known.position().x + 2f, known.position().y,
                known.position().z - 2f, new Quaternionf().rotationY(0.9f));

        Outcome outcome = solve(rig, asset, goalLocal);
        assertEquals(IkSolveStatus.SATISFIED, outcome.result().status(),
                String.valueOf(outcome.result().diagnostics()));
        // Constant X/Z stay at their authored absolute solve-space coordinates instead of moving with
        // the skeleton root transform; bone-derived Y follows the goal bone (whose absolute Y is
        // known.y + rootTranslation.y).
        Vector3f expected = new Vector3f(constantPose.position().x,
                known.position().y + rootTranslation.y, constantPose.position().z);
        assertNear(expected, outcome.actual().position(), 1.0e-3f);
        // Constant orientation also stays absolute rather than rotating with the root transform.
        assertTrue(DlsPoseAssertions.orientationResidual(constantPose, outcome.actual()) <= 1.0e-3);
    }
}
