package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * Same-frame visibility of upstream chain writes to downstream BONE targets and constant_channels
 * parent frames, plus rollback/snapshot and old-asset regression coverage.
 */
class IkRuntimeSameFrameTargetTest {

    private static final float TOLERANCE = 0.01f;
    private static final IkTaskMask POSITION_MASK = new IkTaskMask(true, true, true, false, false, false);
    private static final IkTaskWeights POSITION_WEIGHTS = new IkTaskWeights(1f, 0f);

    private record TwoChainRig(Skeleton skeleton, Map<String, Bone> bindings, Bone rig, Bone aBase,
            Bone aTip, Bone bBase, Bone bTip, Bone goalParent, Bone goal) {
    }

    /**
     * Deterministic one-link solver: places the effector on a +Z local segment at the requested
     * target by rotating its base about Y. Also records the resolved target for every chain.
     */
    private static final class YawSolverProvider implements IkSolverProvider {

        private static final Set<IkCapability> CAPABILITIES = Set.of(
                IkCapability.POSITION, IkCapability.FREE_ROTATION);

        private final Set<String> unsupported = new HashSet<>();
        final Map<String, Vector3f> seenTargets = new LinkedHashMap<>();

        @Override
        public String id() {
            return "test:sameframe";
        }

        @Override
        public Set<IkCapability> capabilities() {
            return CAPABILITIES;
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            return new IkSolver() {
                @Override
                public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
                    Vector3f target = new Vector3f(request.target().pose().position());
                    seenTargets.put(chain.id(), target);
                    if (unsupported.contains(chain.id())) {
                        return IkSolveAttempt.of(IkSolveStatus.UNSUPPORTED);
                    }
                    Bone base = chain.links().get(0);
                    Vector3f basePosition = pose.readAbsolute(base, new Transform()).getPosition();
                    Vector3f direction = new Vector3f(target).sub(basePosition);
                    float yaw = (float) Math.atan2(direction.x, direction.z);
                    candidate.setCorrection(base, new Transform().mul(new Quaternionf().rotateY(yaw)));
                    candidate.refreshFrom(chain.root());
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }

                @Override
                public void close() {
                }
            };
        }
    }

    private static SolverSettings settings(String algorithm) {
        return new SolverSettings(algorithm, 0.005f, 0.05f, 1.5f, 256,
                0, 0, 0, 0f, 0f, 0f, new float[0], "");
    }

    private static JointDefinition free(String role) {
        return RuntimeIkFixtures.free(role);
    }

    private static TargetDefinition externalPosition(String id) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.EXTERNAL, null, null, null, null,
                POSITION_MASK, POSITION_WEIGHTS, null);
    }

    private static TargetDefinition bonePosition(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.BONE, role, null, null, null,
                POSITION_MASK, POSITION_WEIGHTS, null);
    }

    private static TwoChainRig simpleRig(boolean withGoalSibling, boolean withGoalParent) {
        Bone rig = RuntimeIkFixtures.bone("rig", 0f, 0f, 0f);
        Bone aBase = RuntimeIkFixtures.bone("aBase", 0f, 0f, 0f);
        Bone aTip = RuntimeIkFixtures.bone("aTip", 0f, 0f, 2f);
        Bone bBase = RuntimeIkFixtures.bone("bBase", 4f, 0f, 0f);
        Bone bTip = RuntimeIkFixtures.bone("bTip", 0f, 0f, 2f);
        RuntimeIkFixtures.attach(rig, aBase);
        RuntimeIkFixtures.attach(aBase, aTip);
        RuntimeIkFixtures.attach(rig, bBase);
        RuntimeIkFixtures.attach(bBase, bTip);
        List<Bone> bones = new ArrayList<>(List.of(rig, aBase, aTip, bBase, bTip));
        Bone goalParent = null;
        Bone goal = null;
        if (withGoalParent) {
            goalParent = RuntimeIkFixtures.bone("goalParent", 0f, 1f, 0f);
            goal = RuntimeIkFixtures.bone("goal", 0f, 0f, 0f);
            RuntimeIkFixtures.attach(aBase, goalParent);
            RuntimeIkFixtures.attach(goalParent, goal);
            bones.add(goalParent);
            bones.add(goal);
        } else if (withGoalSibling) {
            goal = RuntimeIkFixtures.bone("goal", 2f, 0f, 0f);
            RuntimeIkFixtures.attach(rig, goal);
            bones.add(goal);
        }
        Skeleton skeleton = RuntimeIkFixtures.skeleton(rig, bones);
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("aBase", aBase);
        bindings.put("aTip", aTip);
        bindings.put("bBase", bBase);
        bindings.put("bTip", bTip);
        if (goal != null) {
            bindings.put("goal", goal);
        }
        return new TwoChainRig(skeleton, bindings, rig, aBase, aTip, bBase, bTip, goalParent, goal);
    }

    private static TwoChainRig constantChannelsRig() {
        Bone rig = RuntimeIkFixtures.bone("rig", 0f, 0f, 0f);
        Bone aBase = RuntimeIkFixtures.bone("aBase", 0f, 0f, 0f);
        Bone aTip = RuntimeIkFixtures.bone("aTip", 0f, 0f, 2f);
        Bone goalParent = RuntimeIkFixtures.bone("goalParent", 0f, 1f, 0f);
        Bone goal = RuntimeIkFixtures.bone("goal", 0f, 0f, 0f);
        Bone bBase = RuntimeIkFixtures.bone("bBase", 4f, 1f, 0f);
        Bone bTip = RuntimeIkFixtures.bone("bTip", 0f, 0f, 2f);
        RuntimeIkFixtures.attach(rig, aBase);
        RuntimeIkFixtures.attach(aBase, aTip);
        RuntimeIkFixtures.attach(aBase, goalParent);
        RuntimeIkFixtures.attach(goalParent, goal);
        RuntimeIkFixtures.attach(rig, bBase);
        RuntimeIkFixtures.attach(bBase, bTip);
        List<Bone> bones = new ArrayList<>(List.of(rig, aBase, aTip, goalParent, goal, bBase, bTip));
        Skeleton skeleton = RuntimeIkFixtures.skeleton(rig, bones);
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("aBase", aBase);
        bindings.put("aTip", aTip);
        bindings.put("goal", goal);
        bindings.put("bBase", bBase);
        bindings.put("bTip", bTip);
        return new TwoChainRig(skeleton, bindings, rig, aBase, aTip, bBase, bTip, goalParent, goal);
    }

    private static IkAssetDefinition asset(String algorithm, TargetDefinition targetB) {
        ChainDefinition chainA = RuntimeIkFixtures.chain("chainA", "aBase",
                List.of(free("aBase")), "aTip", null, "targetA", settings(algorithm));
        ChainDefinition chainB = RuntimeIkFixtures.chain("chainB", "bBase",
                List.of(free("bBase")), "bTip", null, "targetB", settings(algorithm));
        List<String> roleList = new ArrayList<>(List.of("aBase", "aTip", "bBase", "bTip"));
        if (targetB.sourceRole() != null && !roleList.contains(targetB.sourceRole())) {
            roleList.add(targetB.sourceRole());
        }
        return new IkAssetDefinition(1, List.copyOf(roleList), List.of(chainA, chainB),
                List.of(externalPosition("targetA"), targetB), List.of());
    }

    private static BoundIkRig bind(IkAssetDefinition asset, TwoChainRig rig, YawSolverProvider provider) {
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(asset, rig.skeleton(), rig.bindings(),
                IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return bound.rig().orElseThrow();
    }

    private static IkRuntime runtime(BoundIkRig rig, YawSolverProvider provider) {
        return IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
    }

    private static void assertNear(Vector3f expected, Vector3f actual, String message) {
        assertEquals(0f, expected.distance(actual), TOLERANCE,
                () -> message + ": expected " + expected + " but was " + actual);
    }

    @Test
    void downstreamBoneTargetSeesUpstreamCommitInSameEvaluate() {
        TwoChainRig rig = simpleRig(false, false);
        YawSolverProvider provider = new YawSolverProvider();
        BoundIkRig bound = bind(asset(provider.id(), bonePosition("targetB", "aTip")), rig, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntime runtime = runtime(bound, provider);
        try {
            assertTrue(runtime.setTarget("targetA", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("chainA").orElseThrow().status(),
                    () -> String.valueOf(evaluation.result("chainA").orElseThrow()));
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("chainB").orElseThrow().status(),
                    () -> String.valueOf(evaluation.result("chainB").orElseThrow()));
            assertNear(new Vector3f(2f, 0f, 0f), pose.absolutePosition(rig.aTip()),
                    "upstream effector should reach its target");
            assertNear(new Vector3f(2f, 0f, 0f), pose.absolutePosition(rig.bTip()),
                    "downstream effector must follow the refreshed upstream tip in one evaluate");
            assertNear(new Vector3f(2f, 0f, 0f), provider.seenTargets.get("chainB"),
                    "downstream BONE target must resolve to the committed upstream tip");
        } finally {
            runtime.close();
        }
    }

    @Test
    void downstreamConstantChannelsParentFrameSeesUpstreamCommitInSameEvaluate() {
        TwoChainRig rig = constantChannelsRig();
        YawSolverProvider provider = new YawSolverProvider();
        IkTaskMask constantChannels = new IkTaskMask(true, true, true, false, false, false);
        IkPose constantPose = new IkPose(new Vector3f(0f, 0f, 2f), new Quaternionf());
        TargetDefinition targetB = new TargetDefinition("targetB", TargetMode.POSITION, SourceKind.BONE,
                "goal", null, constantPose, null, POSITION_MASK, POSITION_WEIGHTS, constantChannels);
        BoundIkRig bound = bind(asset(provider.id(), targetB), rig, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntime runtime = runtime(bound, provider);
        try {
            assertTrue(runtime.setTarget("targetA", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("chainB").orElseThrow().status(),
                    () -> String.valueOf(evaluation.result("chainB").orElseThrow()));
            // constant_pose (0,0,2) is expressed in goalParent's frame; after aBase rotates +90
            // about Y, goalParent's committed frame moves it to (2,1,0).
            assertNear(new Vector3f(2f, 1f, 0f), provider.seenTargets.get("chainB"),
                    "constant_channels parent frame must refresh after upstream commit");
            assertNear(new Vector3f(2f, 1f, 0f), pose.absolutePosition(rig.bTip()),
                    "downstream effector must reach the refreshed constant-channel goal");
        } finally {
            runtime.close();
        }
    }

    @Test
    void failedUpstreamRollbackDoesNotPolluteDownstreamTarget() {
        TwoChainRig rig = simpleRig(false, false);
        YawSolverProvider provider = new YawSolverProvider();
        BoundIkRig bound = bind(asset(provider.id(), bonePosition("targetB", "aTip")), rig, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntimeCrossChainIsolationTest.FailOnceWriter writer =
                new IkRuntimeCrossChainIsolationTest.FailOnceWriter(pose);
        IkRuntime runtime = runtime(bound, provider);
        try {
            assertTrue(runtime.setTarget("targetA", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult chainA = runtime.evaluate(writer, writer).result("chainA").orElseThrow();
            assertEquals(IkSolveStatus.BACKEND_ERROR, chainA.status());
            assertEquals(IkPoseDisposition.UNCHANGED, chainA.poseDisposition());
            assertTrue(pose.correctionCopy(rig.aBase()).isIdentity());
            assertNear(new Vector3f(0f, 0f, 2f), pose.absolutePosition(rig.aTip()),
                    "rolled-back upstream pose must remain at the initial tip");
            assertNear(new Vector3f(0f, 0f, 2f), provider.seenTargets.get("chainB"),
                    "downstream target must not observe the discarded upstream candidate");
        } finally {
            runtime.close();
        }
    }

    @Test
    void snapshotRestoreKeepsSameFrameTargetResolutionConsistent() {
        TwoChainRig rig = simpleRig(false, false);
        YawSolverProvider provider = new YawSolverProvider();
        BoundIkRig bound = bind(asset(provider.id(), bonePosition("targetB", "aTip")), rig, provider);
        RuntimeIkFixtures.TestPose firstPose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntime runtime = runtime(bound, provider);
        try {
            assertTrue(runtime.setTarget("targetA", RuntimeIkFixtures.input(2f, 0f, 0f)));
            runtime.evaluate(firstPose);
            var snapshot = runtime.snapshot();

            RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(rig.skeleton());
            IkEvaluationResult restored = runtime.restore(snapshot, restoredPose);
            assertEquals(IkSolveStatus.SATISFIED,
                    restored.result("chainA").orElseThrow().status(),
                    () -> String.valueOf(restored.result("chainA").orElseThrow()));
            assertEquals(IkSolveStatus.SATISFIED,
                    restored.result("chainB").orElseThrow().status(),
                    () -> String.valueOf(restored.result("chainB").orElseThrow()));
            assertNear(new Vector3f(2f, 0f, 0f), restoredPose.absolutePosition(rig.aTip()),
                    "restored upstream correction should reach its target");
            assertNear(new Vector3f(2f, 0f, 0f), restoredPose.absolutePosition(rig.bTip()),
                    "restored downstream chain must still see the same-frame upstream target");
            assertNear(new Vector3f(2f, 0f, 0f), provider.seenTargets.get("chainB"),
                    "restored target resolution must use the committed upstream pose");
        } finally {
            runtime.close();
        }
    }

    @Test
    void targetOutsideDriverSubtreeKeepsOldBehavior() {
        TwoChainRig rig = simpleRig(true, false);
        YawSolverProvider provider = new YawSolverProvider();
        BoundIkRig bound = bind(asset(provider.id(), bonePosition("targetB", "goal")), rig, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
        IkRuntime runtime = runtime(bound, provider);
        try {
            assertTrue(runtime.setTarget("targetA", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("chainA").orElseThrow().status());
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("chainB").orElseThrow().status());
            assertNear(new Vector3f(2f, 0f, 0f), provider.seenTargets.get("chainB"),
                    "an untouched BONE target source must keep its original pose");
            assertNear(new Vector3f(2f, 0f, 0f), pose.absolutePosition(rig.bTip()),
                    "downstream chain must reach the fixed BONE target as before");
            assertNear(new Vector3f(2f, 0f, 0f), pose.absolutePosition(rig.goal()),
                    "target bone outside the driver subtree must not move");
        } finally {
            runtime.close();
        }
    }
}
