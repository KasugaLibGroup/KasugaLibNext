package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标模式，替代原稿的 mode 字符串。position/pose/legacy_direction 决定默认 mask/weights，
 * 不改变运行时的求解空间或坐标约定。
 */
public enum TargetMode {
    POSITION,
    POSE,
    LEGACY_DIRECTION
}
