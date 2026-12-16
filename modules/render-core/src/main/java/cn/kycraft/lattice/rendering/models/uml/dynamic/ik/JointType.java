package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 本稿列出的每种 joint；未到支持阶段时由 binder/provider 返回 UNSUPPORTED，
 * 但字段形状在定义阶段全部可表达。
 */
public enum JointType {
    FREE_ROTATION,
    FIXED,
    LEGACY_EULER,
    LEGACY_HINGE,
    LEGACY_ROTOR,
    HINGE,
    ROTOR,
    SWING_TWIST,
    PRISMATIC
}
