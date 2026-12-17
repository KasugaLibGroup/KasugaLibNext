package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 纯合成 fixture：不依赖模型资产、Bone 或 Skeleton，只构造合法的定义片段供各测试复用。
 */
final class IkTestFixtures {

    static final float CALIKO_POSITION_TOLERANCE = 0.000625f;

    private IkTestFixtures() {
    }

    static IkPose identityPose() {
        return new IkPose(new Vector3f(), new Quaternionf());
    }

    static IkPose pose(float x, float y, float z) {
        return new IkPose(new Vector3f(x, y, z), new Quaternionf());
    }

    static JointDefinition freeLink(String role) {
        return new JointDefinition(role, JointType.FREE_ROTATION, null, null, null, null,
                0f, 0f, null, null, 0f, null, null);
    }

    static JointDefinition fixedLink(String role) {
        return new JointDefinition(role, JointType.FIXED, null, null, null, null,
                0f, 0f, null, null, 0f, null, null);
    }

    static JointDefinition hinge(String role, float minRadians, float maxRadians) {
        return new JointDefinition(role, JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                minRadians, maxRadians, null, null, 0f, null, null);
    }

    static JointDefinition hinge(String role) {
        return hinge(role, (float) -Math.PI / 2f, (float) Math.PI / 2f);
    }

    static SolverSettings caliko() {
        return SolverSettings.calikoDefaults();
    }

    static SolverSettings dls() {
        return new SolverSettings("lattice:dls", 0.000625f, 0.0017453293f, 0.7853982f, 256,
                0, 0, 32, 0.05f, 0.25f, 0.5f, new float[] { 1f, 1f, 1f, 1f, 1f, 1f }, "previous");
    }

    static TargetDefinition boneTarget(String id, String sourceRole) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.BONE, sourceRole,
                null, null, null, null, null, null);
    }

    static TargetDefinition constantTarget(String id) {
        return new TargetDefinition(id, TargetMode.POSE, SourceKind.CONSTANT, null,
                null, identityPose(), null, null, null, null);
    }

    static ChainDefinition chain(String id, String root, List<JointDefinition> links,
            String effectorRole, String targetId) {
        return chain(id, root, links, effectorRole, null, targetId);
    }

    static ChainDefinition chain(String id, String root, List<JointDefinition> links,
            String effectorRole, JointDefinition terminalJoint, String targetId) {
        return new ChainDefinition(id, root, links, effectorRole, identityPose(), terminalJoint,
                targetId, null, null, null);
    }

    static ChainDefinition positionChain(String chainId, String targetId) {
        return chain(chainId, "base",
                List.of(freeLink("base"), freeLink("arm")), "tip", targetId);
    }

    /**
     * 最小合法资产：一条两 link 位置链、一个 BONE 目标、无 diamond；全部 role 均已声明。
     */
    static IkAssetDefinition minimalAsset() {
        return new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"),
                List.of(positionChain("support", "goal_target")),
                List.of(boneTarget("goal_target", "goal")),
                List.of());
    }

    static <T> List<T> mutableListOf(T... values) {
        List<T> list = new ArrayList<>(values.length);
        for (T value : values) {
            list.add(value);
        }
        return list;
    }
}
