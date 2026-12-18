package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 纯合成绑定 fixture：程序化构造 Bone 树与定义，不依赖模型资产、MC 或 GL。
 */
final class IkBindFixtures {

    static final List<String> BASIC_ROLES = List.of("base", "arm", "tip", "goal");

    private IkBindFixtures() {
    }

    // ------------------------------------------------------------------
    // Bones / Skeleton
    // ------------------------------------------------------------------

    static Bone bone(String name, float x, float y, float z) {
        return new Bone(name, new Transform().translate(x, y, z), null);
    }

    static void attach(Bone parent, Bone child) {
        Bone[] current = parent.getChildren();
        Bone[] updated = current == null
                ? new Bone[] { child }
                : Arrays.copyOf(current, current.length + 1);
        if (current != null) {
            updated[current.length] = child;
        }
        parent.setChildren(updated);
        child.setParent(parent);
    }

    static Skeleton skeleton(Bone root, Bone... bones) {
        return new Skeleton(bones, root, new Anchor[0], null, new Transform());
    }

    static Skeleton skeleton(Bone root, List<Bone> bones) {
        return skeleton(root, bones.toArray(new Bone[0]));
    }

    /**
     * rig(root) → base → arm → tip，另有与 base 平级的 goal 目标骨骼。
     */
    static Rig basicRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone base = bone("base", 0f, 0f, 0f);
        Bone arm = bone("arm", 0f, 1f, 0f);
        Bone tip = bone("tip", 0f, 0f, 1f);
        Bone goal = bone("goal", 5f, 0f, 0f);
        attach(rig, base);
        attach(base, arm);
        attach(arm, tip);
        attach(rig, goal);
        Skeleton skeleton = skeleton(rig, rig, base, arm, tip, goal);
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("base", base);
        bindings.put("arm", arm);
        bindings.put("tip", tip);
        bindings.put("goal", goal);
        return new Rig(skeleton, bindings, rig, base, arm, tip, goal);
    }

    /** 绑定入口所需的 bone 引用；测试用它断言解析结果。 */
    record Rig(Skeleton skeleton, Map<String, Bone> bindings, Bone rig, Bone base, Bone arm,
            Bone tip, Bone goal) {
    }

    // ------------------------------------------------------------------
    // Joints
    // ------------------------------------------------------------------

    static JointDefinition free(String role) {
        return new JointDefinition(role, JointType.FREE_ROTATION, null, null, null, null,
                0f, 0f, null, null, 0f, null, null);
    }

    static JointDefinition fixed(String role) {
        return new JointDefinition(role, JointType.FIXED, null, null, null, null,
                0f, 0f, null, null, 0f, null, null);
    }

    static JointDefinition legacyEuler(String role) {
        return new JointDefinition(role, JointType.LEGACY_EULER, null, null, null, null,
                0f, 0f, new float[] { -1f, -1f, -1f }, new float[] { 1f, 1f, 1f }, 0f, null, null);
    }

    static JointDefinition hinge(String role) {
        return new JointDefinition(role, JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                (float) -Math.PI / 2f, (float) Math.PI / 2f, null, null, 0f, null, null);
    }

    static JointDefinition legacyHinge(String role) {
        return new JointDefinition(role, JointType.LEGACY_HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                -1f, 1f, null, null, 0f, null, null);
    }

    static JointDefinition legacyRotor(String role) {
        return new JointDefinition(role, JointType.LEGACY_ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.3f, null, null);
    }

    static JointDefinition rotor(String role) {
        return new JointDefinition(role, JointType.ROTOR, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.3f, null, null);
    }

    static JointDefinition swingTwist(String role) {
        return new JointDefinition(role, JointType.SWING_TWIST, null, null,
                new Vector3f(0f, 1f, 0f), null, 0f, 0f, null, null, 0.3f, -0.1f, 0.1f);
    }

    static JointDefinition prismatic(String role) {
        return new JointDefinition(role, JointType.PRISMATIC, null, null,
                new Vector3f(0f, 1f, 0f), null, -0.5f, 0.5f, null, null, 0f, null, null);
    }

    // ------------------------------------------------------------------
    // Targets
    // ------------------------------------------------------------------

    static IkPose identityPose() {
        return new IkPose(new Vector3f(), new Quaternionf());
    }

    static IkPose offsetPose(float z) {
        return new IkPose(new Vector3f(0f, 0f, z), new Quaternionf());
    }

    static TargetDefinition bonePosition(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.BONE, role,
                null, null, null, null, null, null);
    }

    static TargetDefinition bonePose(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSE, SourceKind.BONE, role,
                null, null, null, null, null, null);
    }

    static TargetDefinition bonePoseWithoutOrientation(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSE, SourceKind.BONE, role,
                null, null, null,
                new IkTaskMask(true, true, true, false, false, false),
                new IkTaskWeights(1f, 0f), null);
    }

    static TargetDefinition boneLegacyDirection(String id, String role) {
        return new TargetDefinition(id, TargetMode.LEGACY_DIRECTION, SourceKind.BONE, role,
                null, null, null, null, null, null);
    }

    static TargetDefinition constantPosition(String id) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.CONSTANT, null,
                null, identityPose(), null, null, null, null);
    }

    static TargetDefinition externalPosition(String id) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.EXTERNAL, null,
                null, null, null, null, null, null);
    }

    static TargetDefinition partialPosition(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.BONE, role,
                null, null, null,
                new IkTaskMask(true, false, false, false, false, false),
                new IkTaskWeights(1f, 0f), null);
    }

    static TargetDefinition orientationOnly(String id, String role) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.BONE, role,
                null, null, null,
                new IkTaskMask(false, false, false, true, false, false),
                new IkTaskWeights(0f, 1f), null);
    }

    // ------------------------------------------------------------------
    // Chains / assets
    // ------------------------------------------------------------------

    static ChainDefinition chain(String id, String root, List<JointDefinition> links, String effector,
            String targetId) {
        return new ChainDefinition(id, root, links, effector, null, null, targetId, null, null, null);
    }

    static ChainDefinition chain(String id, String root, List<JointDefinition> links, String effector,
            IkPose effectorOffset, JointDefinition terminalJoint, String targetId, SolverSettings solver) {
        return new ChainDefinition(id, root, links, effector, effectorOffset, terminalJoint, targetId,
                solver, null, null);
    }

    static ChainDefinition basicChain(String id, String targetId) {
        return chain(id, "base", List.of(free("base"), free("arm")), "tip", targetId);
    }

    static IkAssetDefinition basicAsset() {
        return asset(BASIC_ROLES, List.of(basicChain("support", "goalTarget")),
                List.of(bonePosition("goalTarget", "goal")), List.of());
    }

    static IkAssetDefinition singleChainAsset(List<String> roles, ChainDefinition chain,
            TargetDefinition target) {
        return asset(roles, List.of(chain), List.of(target), List.of());
    }

    static IkAssetDefinition asset(List<String> roles, List<ChainDefinition> chains,
            List<TargetDefinition> targets, List<DiamondDefinition> diamonds) {
        return new IkAssetDefinition(1, roles, chains, targets, diamonds);
    }

    static SolverSettings dls() {
        return new SolverSettings("lattice:dls", 0.000625f, 0.0017453293f, 0.7853982f, 256,
                0, 0, 32, 0.05f, 0.25f, 0.5f, new float[] { 1f, 1f, 1f, 1f, 1f, 1f }, "previous");
    }

    static SolverSettings unknownAlgorithm() {
        return new SolverSettings("lattice:custom", 0.000625f, 0.0017453293f, 0.7853982f, 256,
                0, 0, 0, 0f, 0f, 0f, new float[0], "");
    }

    static <T> List<T> mutableList(T... values) {
        return new ArrayList<>(List.of(values));
    }

    static Map<String, Bone> mapOf(Object... pairs) {
        Map<String, Bone> map = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            map.put((String) pairs[index], (Bone) pairs[index + 1]);
        }
        return map;
    }
}
