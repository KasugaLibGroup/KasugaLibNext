package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * DOF 参考基准，替代 input/bind 文本值。机械 joint 默认 BIND 零位，legacy/free/fixed 默认 INPUT。
 */
public enum JointReference {
    INPUT,
    BIND
}
