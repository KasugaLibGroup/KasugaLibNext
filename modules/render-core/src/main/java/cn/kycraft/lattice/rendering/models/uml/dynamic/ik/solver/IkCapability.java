package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

/**
 * 求解器可声明的能力。binder 在绑定阶段按定义/任务推导所需能力并与 provider 快照比对；
 * runtime 在每次 evaluate 前按当前 mask/weights 再次比对，并在写入候选后校验实际 correction。
 * 未实现的行为必须通过缺少对应能力显式拒绝，不能静默忽略字段。
 */
public enum IkCapability {
    /** 位置任务：完整或已声明的部分 xyz 位置求解。 */
    POSITION,
    /** 无约束三维局部旋转 link。 */
    FREE_ROTATION,
    /** XYZ Euler 盒投影的 legacy link。 */
    LEGACY_EULER,
    /** 独立 effector 旋转对齐，而不是耦合位置/朝向求解。 */
    TERMINAL_ORIENTATION,
    /** 位置与朝向在同一 Jacobian/求解循环中耦合求解（DLS 类）。 */
    COUPLED_POSE,
    /** 支持 terminal joint（独立末端 DOF）。 */
    TERMINAL_JOINT,
    /** 单轴机械 hinge 及其硬限位。 */
    HINGE,
    /** Explicit per-axis authorization, independently of the joint type preset. */
    PER_AXIS_DOF,
    /** Two or three BIND joint-frame Euler rotation variables with independent hard limits. */
    SPHERICAL,
    /** cone 限制的 rotor 家族。 */
    ROTOR,
    /** cone + twist 限制。 */
    SWING_TWIST,
    /** 单轴位移关节。 */
    PRISMATIC,
    /** Bounded BIND-frame translation variables, independently of rotation variables. */
    TRANSLATION,
    /** 旧 Hinge adapter 字段。 */
    LEGACY_HINGE,
    /** 旧 Rotor adapter 字段。 */
    LEGACY_ROTOR,
    /** 0 DOF 的 FIXED link（锁定本步输入或零位）。 */
    FIXED_JOINT,
    /** 非完整 xyz 位置 mask。 */
    PARTIAL_POSITION_MASK,
    /** 非 identity 的 effector offset。 */
    EFFECTOR_OFFSET,
    /** 非 identity 的 joint frameOrientation。 */
    JOINT_FRAME,
    /** BIND 参考基准（而非 INPUT）。 */
    BIND_REFERENCE,
    /** LEGACY_DIRECTION 目标投影。 */
    LEGACY_DIRECTION
}
