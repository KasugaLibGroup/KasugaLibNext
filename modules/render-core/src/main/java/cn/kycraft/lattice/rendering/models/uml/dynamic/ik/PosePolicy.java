package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 姿态策略，替代原稿的 posePolicy 字符串字段。限制 owned DOF 写回，不携带姿态状态。
 */
public enum PosePolicy {
    COMPOSE,
    LEGACY_REPLACE_LOCAL
}
