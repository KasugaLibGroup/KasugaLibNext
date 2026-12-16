package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.ResolvedAxis;

/**
 * 一个 link 或 terminal DOF 的 joint 字段。组件构造后不变、可跨模型共享、不含 Bone，绑定后不得回改；
 * 数组与 JOML 值深复制，访问器也不泄漏可变引用。字段组合由 {@link JointType} 决定。
 */
public record JointDefinition(
        /** 单位：无。非空 role 标识此关节驱动的骨骼角色，不存 Bone。 */
        String role,
        /** 单位：无。类型决定 min/max、Euler、cone/twist 与 axis 的字段组合，null 拒绝。 */
        JointType type,
        /** 单位：无。默认 legacy/free/fixed 为 INPUT、机械 joint 为 BIND，指定 DOF 零位基准。 */
        JointReference reference,
        /** 单位：无量纲 quaternion。默认 identity 且有限、单位长；定义局部 frame。 */
        Quaternionf frameOrientation,
        /** 单位：无量纲单位向量。hinge/rotor/prismatic 所用局部轴，不保存 Bone。 */
        Vector3f axis,
        /** 单位：无量纲单位向量。hinge 的零角方向，与 axis 正交。 */
        Vector3f referenceDirection,
        /** 单位：hinge 为 radian、prismatic 为 block，其他类型必须为 0；不得 NaN/Infinity。 */
        float min,
        /** 单位：hinge 为 radian、prismatic 为 block，其他类型必须为 0；不得小于 min。 */
        float max,
        /** 单位：每项 radian。LEGACY_EULER 必须三项；LEGACY_HINGE/LEGACY_ROTOR 可附带旧 Euler 限制。 */
        float[] legacyEulerMin,
        /** 单位：每项 radian。与 legacyEulerMin 成对且逐轴不小于下界；构造和访问均复制。 */
        float[] legacyEulerMax,
        /** 单位：ROTOR/SWING_TWIST/LEGACY_ROTOR 为 radian，其余类型必须为 0；有效范围 0..π。 */
        float coneAngle,
        /** 单位：radian。仅 SWING_TWIST/LEGACY_ROTOR 可设，与 twistMax 成对；null 表示无下界。 */
        Float twistMin,
        /** 单位：radian。仅 SWING_TWIST/LEGACY_ROTOR 可设，与 twistMin 成对；null 表示无上界。 */
        Float twistMax,
        /** Optional explicit six-axis authorization, relative to BIND. */
        JointDofLimits dof) {

    /** Source-compatible preset constructor. */
    public JointDefinition(String role, JointType type, JointReference reference, Quaternionf frameOrientation,
            Vector3f axis, Vector3f referenceDirection, float min, float max, float[] legacyEulerMin,
            float[] legacyEulerMax, float coneAngle, Float twistMin, Float twistMax) {
        this(role, type, reference, frameOrientation, axis, referenceDirection, min, max,
                legacyEulerMin, legacyEulerMax, coneAngle, twistMin, twistMax, null);
    }

    public JointDefinition {
        role = IkValidation.requireIdentifier(role, "joint.role");
        if (type == null) {
            throw new IllegalArgumentException("joint.type must not be null");
        }
        reference = reference == null ? (dof == null ? IkValidation.defaultReference(type) : JointReference.BIND)
                : reference;
        if (dof != null && reference != JointReference.BIND) {
            throw new IllegalArgumentException("dof limits are relative to BIND; INPUT is not supported");
        }
        frameOrientation = frameOrientation == null ? new Quaternionf() : new Quaternionf(frameOrientation);
        IkValidation.requireUnitQuaternion(frameOrientation, "joint.frameOrientation");
        axis = axis == null ? null : new Vector3f(axis);
        referenceDirection = referenceDirection == null ? null : new Vector3f(referenceDirection);
        legacyEulerMin = IkValidation.copyOptional(legacyEulerMin);
        legacyEulerMax = IkValidation.copyOptional(legacyEulerMax);
        /** 单位：rad/block。标量界限必须有限有序。 */
        if (!Float.isFinite(min) || !Float.isFinite(max) || min > max) {
            throw new IllegalArgumentException("joint min/max must be finite and ordered");
        }
        /** 单位：radian。coneAngle 必须有限且在球面范围内。 */
        if (!Float.isFinite(coneAngle) || coneAngle < 0f || coneAngle > (float) Math.PI) {
            throw new IllegalArgumentException("joint coneAngle must be in [0, pi]");
        }
        /** 单位：radian。twist bounds 要么同时为空，要么有限且有序。 */
        if ((twistMin == null) != (twistMax == null)
                || (twistMin != null && (!Float.isFinite(twistMin) || !Float.isFinite(twistMax)
                        || twistMin > twistMax))) {
            throw new IllegalArgumentException("joint twist bounds must be absent or finite and ordered");
        }
        if (dof == null) {
            validateJointShape(type, min, max, legacyEulerMin, legacyEulerMax, coneAngle, twistMin, twistMax,
                    axis, referenceDirection);
        } else {
            if (min != 0f || max != 0f || legacyEulerMin != null || legacyEulerMax != null
                    || coneAngle != 0f || twistMin != null || twistMax != null) {
                throw new IllegalArgumentException("dof cannot coexist with preset limit fields");
            }
            if (type == JointType.HINGE) {
                int frameAxis = hingeFrameAxis(axis);
                RotationDofLimits rotation = dof.rotation();
                int active = 0;
                if (rotation != null) {
                    for (int index = 0; index < 3; index++) {
                        if (rotation.axis(index).state() != DofState.LOCKED) {
                            active++;
                            if (index != frameAxis) {
                                throw new IllegalArgumentException("axis does not match the unlocked rotation DOF axis");
                            }
                        }
                    }
                }
                // A fully locked joint is schema-valid and rejected as FIXED by the runtime.
                if (active > 1) {
                    throw new IllegalArgumentException("HINGE dof requires a single unlocked rotation axis");
                }
                if (!IkValidation.unitVector(referenceDirection)
                        || Math.abs(axis.dot(referenceDirection)) > 1.0e-4f) {
                    throw new IllegalArgumentException("reference_direction must be unit and orthogonal to axis");
                }
            } else if (type == JointType.PRISMATIC) {
                int frameAxis = hingeFrameAxis(axis);
                if (referenceDirection != null) {
                    throw new IllegalArgumentException("PRISMATIC does not use reference_direction");
                }
                if (dof.translation() != null) {
                    for (int index = 0; index < 3; index++) {
                        if (dof.translation().axis(index).state() != DofState.LOCKED && index != frameAxis) {
                            throw new IllegalArgumentException("axis does not match the unlocked translation DOF axis");
                        }
                    }
                }
            } else if (axis != null || referenceDirection != null) {
                throw new IllegalArgumentException("explicit dof uses joint-frame axes; preset axis fields require HINGE or PRISMATIC");
            }
        }
    }

    /** Definition-only expansion; explicit channels override the type preset. */
    public ResolvedJointDof resolveDof() {
        if (dof != null) {
            List<ResolvedAxis> axes = new ArrayList<>(3);
            if (dof.rotation() != null) {
                for (int index = 0; index < 3; index++) {
                    DofAxisLimit limit = dof.rotation().axis(index);
                    if (limit.state() != DofState.LOCKED) {
                        Vector3f direction = new Vector3f().setComponent(index, 1f);
                        frameOrientation.transform(direction).normalize();
                        axes.add(new ResolvedAxis(index, direction, limit.state(), limit.min(), limit.max()));
                    }
                }
            }
            int rotations = axes.size();
            if (dof.translation() != null) {
                for (int index = 0; index < 3; index++) {
                    DofAxisLimit limit = dof.translation().axis(index);
                    if (limit.state() != DofState.LOCKED) {
                        Vector3f direction = new Vector3f().setComponent(index, 1f);
                        frameOrientation.transform(direction).normalize();
                        axes.add(new ResolvedAxis(index, direction, limit.state(), limit.min(), limit.max()));
                    }
                }
            }
            DofKind kind = axes.isEmpty() ? DofKind.FIXED : rotations == 0 ? DofKind.PRISMATIC
                    : axes.size() > rotations ? DofKind.MIXED
                    : rotations == 1 ? DofKind.REVOLUTE : DofKind.SPHERICAL;
            return new ResolvedJointDof(kind, axes, rotations);
        }
        return switch (type) {
            case HINGE -> new ResolvedJointDof(DofKind.REVOLUTE, List.of(new ResolvedAxis(-1,
                    frameOrientation.transform(new Vector3f(axis)).normalize(), DofState.LIMITED, min, max)));
            case PRISMATIC -> new ResolvedJointDof(DofKind.PRISMATIC, List.of(new ResolvedAxis(-1,
                    frameOrientation.transform(new Vector3f(axis)).normalize(), DofState.LIMITED, min, max)));
            case FIXED -> new ResolvedJointDof(DofKind.FIXED, List.of());
            case FREE_ROTATION -> {
                List<ResolvedAxis> axes = new ArrayList<>(3);
                for (int index = 0; index < 3; index++) {
                    Vector3f direction = new Vector3f().setComponent(index, 1f);
                    frameOrientation.transform(direction).normalize();
                    axes.add(new ResolvedAxis(index, direction, DofState.FREE, 0f, 0f));
                }
                yield new ResolvedJointDof(DofKind.SPHERICAL, axes);
            }
            case ROTOR, SWING_TWIST -> new ResolvedJointDof(DofKind.CONE_TWIST, List.of());
            case LEGACY_EULER, LEGACY_HINGE, LEGACY_ROTOR -> new ResolvedJointDof(DofKind.LEGACY, List.of());
        };
    }

    private static int hingeFrameAxis(Vector3f axis) {
        if (IkValidation.unitVector(axis)) {
            for (int index = 0; index < 3; index++) {
                Vector3f expected = new Vector3f().setComponent(index, axis.get(index) < 0f ? -1f : 1f);
                if (axis.distance(expected) <= 1.0e-4f) {
                    return index;
                }
            }
        }
        throw new IllegalArgumentException("axis must match a signed joint-frame X/Y/Z axis");
    }

    @Override
    public Quaternionf frameOrientation() {
        return new Quaternionf(frameOrientation);
    }

    @Override
    public Vector3f axis() {
        return axis == null ? null : new Vector3f(axis);
    }

    @Override
    public Vector3f referenceDirection() {
        return referenceDirection == null ? null : new Vector3f(referenceDirection);
    }

    @Override
    public float[] legacyEulerMin() {
        return legacyEulerMin == null ? null : legacyEulerMin.clone();
    }

    @Override
    public float[] legacyEulerMax() {
        return legacyEulerMax == null ? null : legacyEulerMax.clone();
    }

    /**
     * 单位：按类型为 radian/block。只校验字段组合与数值，不检查 Bone 归属或真实段长。
     */
    private static void validateJointShape(JointType type, float min, float max, float[] eulerMin, float[] eulerMax,
            float cone, Float twistMin, Float twistMax, Vector3f axis, Vector3f referenceDirection) {
        if (type == JointType.PRISMATIC) {
            hingeFrameAxis(axis);
            if (min > 0f || max < 0f || min >= max) {
                throw new IllegalArgumentException("PRISMATIC limits must contain zero and min < max");
            }
            if (referenceDirection != null) {
                throw new IllegalArgumentException("PRISMATIC does not use reference_direction");
            }
        }
        boolean scalar = type == JointType.HINGE || type == JointType.LEGACY_HINGE || type == JointType.PRISMATIC;
        boolean legacyComposite = type == JointType.LEGACY_HINGE || type == JointType.LEGACY_ROTOR;
        boolean coneType = type == JointType.ROTOR || type == JointType.SWING_TWIST || type == JointType.LEGACY_ROTOR;
        /** 单位：radian。LEGACY_EULER 必须有三轴界限；LEGACY_HINGE/LEGACY_ROTOR 可同时保留旧 Euler 限制。 */
        if (type == JointType.LEGACY_EULER ? !IkValidation.threeOrdered(eulerMin, eulerMax)
                : legacyComposite ? !IkValidation.optionalThreeOrdered(eulerMin, eulerMax)
                        : eulerMin != null || eulerMax != null) {
            throw new IllegalArgumentException("joint Euler bounds do not match type");
        }
        /** 单位：rad/block。仅 hinge/legacy_hinge/prismatic 使用 scalar min/max。 */
        if (scalar ? min > max : min != 0f || max != 0f) {
            throw new IllegalArgumentException("joint scalar bounds do not match type");
        }
        /** 单位：radian。cone/twist 仅适用于 rotor 家族，ROTOR 不设独立 twist bounds。 */
        if ((!coneType && cone != 0f)
                || ((type != JointType.SWING_TWIST && type != JointType.LEGACY_ROTOR)
                        && (twistMin != null || twistMax != null))) {
            throw new IllegalArgumentException("joint cone/twist fields do not match type");
        }
        boolean needsAxis = scalar || coneType;
        /** 单位：无量纲。使用轴的类型必须提供单位向量。 */
        if (needsAxis ? !IkValidation.unitVector(axis) : axis != null && !IkValidation.unitVector(axis)) {
            throw new IllegalArgumentException("joint axis is missing or not normalized");
        }
        boolean needsReference = type == JointType.HINGE || type == JointType.LEGACY_HINGE;
        /** 单位：无量纲。hinge 零角参考方向必须为单位向量并与 axis 正交。 */
        if (needsReference ? !IkValidation.unitVector(referenceDirection)
                : referenceDirection != null && !IkValidation.unitVector(referenceDirection)) {
            throw new IllegalArgumentException("joint referenceDirection is missing or not normalized");
        }
        /** 单位：无量纲。hinge 两方向正交，避免局部坐标退化。 */
        if (needsReference && Math.abs(axis.dot(referenceDirection)) > 1.0e-4f) {
            throw new IllegalArgumentException("joint axis and referenceDirection must be orthogonal");
        }
    }
}
