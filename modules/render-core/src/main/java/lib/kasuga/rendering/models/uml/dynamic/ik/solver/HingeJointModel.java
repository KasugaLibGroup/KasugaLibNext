package lib.kasuga.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointReference;
import lib.kasuga.rendering.models.uml.dynamic.ik.DofState;
import lib.kasuga.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import lib.kasuga.rendering.models.uml.math.Transform;

/**
 * 单个 REVOLUTE 的不可变数学模型，保留 HINGE 的原数值路径。q 以 radian 表示，零位是绑定姿态：
 *
 * <pre>
 * R_desiredLocal(q) = R_bind * R_frame * Rot(axis, q) * inverse(R_frame)
 * </pre>
 *
 * <p>{@code axis} 与 {@code referenceDirection} 位于声明的 joint frame 坐标中；两者正交，
 * referenceDirection 是零角测量方向。q 只围绕该轴旋转，bind 之外的自发旋转不属于本关节 DOF。
 * 模型复制所有输入，不保留 Bone、Skeleton 或可修改的 JOML 引用。</p>
 *
 * <p>该类型只供求解器与 runtime 的数学/投影边界使用。bind 的局部变换必须是有限、仿射、
 * 正统一 scale 且无 shear/reflection；不符合的几何明确拒绝，而不是静默产生错误旋转。</p>
 */
public final class HingeJointModel {

    private static final float GEOMETRY_EPSILON = 1.0e-4f;
    private static final float NONZERO_SCALE_SQUARED = 1.0e-12f;
    private static final double TWO_PI = Math.PI * 2.0;

    private final Quaternionf bindRotation;
    private final Quaternionf frameRotation;
    private final Vector3f axis;
    private final Vector3f referenceDirection;
    private final float min;
    private final float max;
    private final boolean limited;

    private HingeJointModel(Quaternionf bindRotation, Quaternionf frameRotation, Vector3f axis,
            Vector3f referenceDirection, float min, float max, boolean limited) {
        this.bindRotation = new Quaternionf(bindRotation).normalize();
        this.frameRotation = new Quaternionf(frameRotation).normalize();
        this.axis = new Vector3f(axis);
        this.referenceDirection = new Vector3f(referenceDirection);
        this.min = min;
        this.max = max;
        this.limited = limited;
    }

    /**
     * 单位：无。从一个 HINGE joint 定义与它的 bind local 构造不可变模型。只接受
     * {@link JointReference#BIND}；INPUT 或非法几何抛出 {@link IllegalArgumentException}。
     */
    public static HingeJointModel from(Transform bindLocal, JointDefinition joint) {
        Objects.requireNonNull(bindLocal, "bindLocal");
        Objects.requireNonNull(joint, "joint");
        if (joint.dof() != null && joint.dof().translation() != null) {
            throw new IllegalArgumentException("translation DOF is not supported");
        }
        var resolved = joint.resolveDof();
        if (resolved.kind() != DofKind.REVOLUTE) {
            throw new IllegalArgumentException("joint kind must be REVOLUTE, was " + resolved.kind());
        }
        if (joint.reference() != JointReference.BIND) {
            throw new IllegalArgumentException("HINGE requires a BIND reference, was " + joint.reference());
        }
        if (!supportsLocalTransform(bindLocal)) {
            throw new IllegalArgumentException(
                    "HINGE bind local must be finite, affine and positive uniform scale without shear/reflection");
        }
        float min = joint.min();
        float max = joint.max();
        if (!Float.isFinite(min) || !Float.isFinite(max) || min > max) {
            throw new IllegalArgumentException("HINGE limits must be finite and ordered");
        }
        Vector3f axis = joint.axis();
        Vector3f reference = joint.referenceDirection();
        boolean limited = true;
        if (joint.dof() != null) {
            var dof = resolved.axes().get(0);
            // Explicit variables always use the positive joint-frame axis, including a signed HINGE preset.
            axis = new Vector3f().setComponent(dof.frameAxis(), 1f);
            reference = reference == null ? new Vector3f().setComponent((dof.frameAxis() + 1) % 3, 1f) : reference;
            min = dof.min();
            max = dof.max();
            limited = dof.state() == DofState.LIMITED;
        }
        if (axis == null || reference == null || !isUnit(axis) || !isUnit(reference)) {
            throw new IllegalArgumentException("HINGE axis and referenceDirection must be unit vectors");
        }
        return new HingeJointModel(bindLocal.getRotation(), joint.frameOrientation(), axis, reference, min, max, limited);
    }

    /** 单位：radian。声明的最小机械角。 */
    public float min() {
        return min;
    }

    /** 单位：radian。声明的最大机械角。 */
    public float max() {
        return max;
    }

    /** 单位：无量纲。joint frame 坐标中的单位轴副本。 */
    public Vector3f axis() {
        return new Vector3f(axis);
    }

    /** 单位：无量纲。joint frame 坐标中的零角参考方向副本。 */
    public Vector3f referenceDirection() {
        return new Vector3f(referenceDirection);
    }

    /**
     * 单位：无量纲。关节轴在该 bone local frame 中的方向 {@code R_frame * axis}。
     * 求解器把它乘上 bone 的绝对旋转即得 solve-space 中的单轴 Jacobian 方向。
     */
    public Vector3f localAxis() {
        return new Quaternionf(frameRotation).transform(new Vector3f(axis)).normalize();
    }

    /** 单位：无量纲。绑定局部旋转副本。 */
    public Quaternionf bindRotation() {
        return new Quaternionf(bindRotation);
    }

    /** 单位：无。q 对应的期望局部旋转；q=0 精确回到 bind 旋转。非有限 q 明确拒绝。 */
    public Quaternionf localRotation(float q) {
        if (!Float.isFinite(q)) {
            throw new IllegalArgumentException("hinge angle must be finite");
        }
        return new Quaternionf(bindRotation)
                .mul(frameRotation)
                .mul(new Quaternionf().rotationAxis(q, axis))
                .mul(new Quaternionf(frameRotation).conjugate())
                .normalize();
    }

    /**
     * 单位：radian。从任意局部旋转提取绕声明轴的标量角。测量在 joint frame 内进行：
     * {@code inverse(R_frame) * inverse(R_bind) * R_local * R_frame} 作用于 referenceDirection，
     * 用 atan2 得到 sin/cos 系数。返回值选择最接近 {@code seed} 的 2*pi 等价分支，
     * 因此不会把已有的大角度或负等价角强行折回 (-pi, pi]。零/非有限 quaternion 明确拒绝；
     * 非有限 seed 保留为“不选支、返回原始 atan2 分支”的回退，不会产生 NaN。
     */
    public float extractAngle(Quaternionf localRotation, float seed) {
        Objects.requireNonNull(localRotation, "localRotation");
        float lengthSquared = localRotation.lengthSquared();
        if (!localRotation.isFinite() || !Float.isFinite(lengthSquared)
                || !(lengthSquared > 1.0e-12f)) {
            throw new IllegalArgumentException(
                    "localRotation must be a finite, normalizable non-zero quaternion");
        }
        Quaternionf local = new Quaternionf(localRotation).normalize();
        Quaternionf inFrame = new Quaternionf(frameRotation).conjugate()
                .mul(new Quaternionf(bindRotation).conjugate())
                .mul(local)
                .mul(frameRotation);
        Vector3f measured = inFrame.transform(new Vector3f(referenceDirection));
        measured.sub(new Vector3f(axis).mul(axis.dot(measured)));
        if (measured.lengthSquared() <= 1.0e-12f) {
            return nearestBranch(0f, seed);
        }
        measured.normalize();
        float cos = Math.clamp(measured.dot(referenceDirection), -1f, 1f);
        Vector3f perpendicular = new Vector3f(axis).cross(referenceDirection);
        float sin = measured.dot(perpendicular);
        return nearestBranch((float) Math.atan2(sin, cos), seed);
    }

    /**
     * 单位：radian。把任意有限角选择为最接近 {@code seed} 的 2*pi 等价分支，然后投影到
     * 声明的硬限位 [min, max]。等价分支在 clamp 之前选择，避免把 q+2*pi 误判越界。
     */
    public float projectAngle(float q, float seed) {
        if (!Float.isFinite(q)) {
            throw new IllegalArgumentException("hinge angle must be finite");
        }
        if (!limited) {
            return nearestBranch(q, seed);
        }
        if (q >= min && q <= max) {
            return q;
        }
        double lowTurns = Math.ceil((min - (double) q) / TWO_PI);
        double highTurns = Math.floor((max - (double) q) / TWO_PI);
        if (lowTurns <= highTurns) {
            double turns = Float.isFinite(seed) ? Math.rint(((double) seed - q) / TWO_PI) : lowTurns;
            turns = Math.max(lowTurns, Math.min(highTurns, turns));
            return (float) (q + turns * TWO_PI);
        }
        return Math.clamp(closestEquivalentOutsideLimits(q, seed), min, max);
    }

    /** 单位：无。q 是否只是绕声明轴的旋转（2*pi 等价角视为同一姿态）。 */
    public boolean isPureLocalRotation(Quaternionf localRotation, float seed) {
        float q = extractAngle(localRotation, seed);
        return rotationDistance(localRotation, localRotation(q)) <= 1.0e-3f;
    }

    /** 单位：radian。q 是否纯单轴且存在落在 [min, max] 内的等价角。 */
    public boolean isLegalLocalRotation(Quaternionf localRotation, float seed) {
        if (!isPureLocalRotation(localRotation, seed)) {
            return false;
        }
        float legal = projectRotation(localRotation, seed);
        return rotationDistance(localRotation, localRotation(legal)) <= 1.0e-3f;
    }

    /**
     * 单位：无。COMPOSE 写回用的只旋转 correction：inverse(R_baseLocal) * R_desiredLocal。
     * baseLocal 的平移和正统一 scale 由 base 保留，correction 本身平移为零。非有限 q 明确拒绝。
     */
    public Transform correction(Transform baseLocal, float q) {
        if (!Float.isFinite(q)) {
            throw new IllegalArgumentException("hinge angle must be finite");
        }
        if (!supportsLocalTransform(baseLocal)) {
            throw new IllegalArgumentException(
                    "HINGE base local must be finite, affine and positive uniform scale without shear/reflection");
        }
        Quaternionf correctionRotation = new Quaternionf(baseLocal.getRotation())
                .conjugate()
                .mul(localRotation(q))
                .normalize();
        return new Transform().mul(correctionRotation);
    }

    /** 单位：无。q 对应的局部旋转 Transform；平移为零。 */
    public Transform localTransform(float q) {
        return new Transform().mul(localRotation(q));
    }

    private float closestEquivalentOutsideLimits(float q, float seed) {
        long base = (long) Math.floor((min - (double) q) / TWO_PI);
        float best = q;
        double bestDistance = Double.POSITIVE_INFINITY;
        double bestSeedDistance = Double.POSITIVE_INFINITY;
        for (long turns = base - 1; turns <= base + 2; turns++) {
            float candidate = (float) (q + turns * TWO_PI);
            double distance = candidate < min ? min - (double) candidate
                    : candidate > max ? (double) candidate - max : 0d;
            double seedDistance = Math.abs((double) candidate - seed);
            if (distance < bestDistance - 1.0e-9
                    || (Math.abs(distance - bestDistance) <= 1.0e-9 && seedDistance < bestSeedDistance)) {
                best = candidate;
                bestDistance = distance;
                bestSeedDistance = seedDistance;
            }
        }
        return best;
    }

    private static float rotationDistance(Quaternionf first, Quaternionf second) {
        Quaternionf relative = new Quaternionf(first)
                .mul(new Quaternionf(second).conjugate())
                .normalize();
        return 2f * (float) Math.acos(Math.clamp(Math.abs(relative.w), 0f, 1f));
    }

    /**
     * 单位：radian。从任意局部旋转提取并投影到合法机械角。
     */
    public float projectRotation(Quaternionf localRotation, float seed) {
        return projectAngle(extractAngle(localRotation, seed), seed);
    }

    /**
     * 单位：无。判断局部变换是否可作为新真关节的 bind/current base：有限、仿射、
     * 正统一 scale、无 shear/reflection。
     */
    public static boolean supportsLocalTransform(Transform local) {
        if (local == null) {
            return false;
        }
        Matrix4f matrix = local.transform();
        if (!matrix.isFinite() || !local.normal().isFinite()) {
            return false;
        }
        if (Math.abs(matrix.m03()) > GEOMETRY_EPSILON
                || Math.abs(matrix.m13()) > GEOMETRY_EPSILON
                || Math.abs(matrix.m23()) > GEOMETRY_EPSILON
                || Math.abs(matrix.m33() - 1f) > GEOMETRY_EPSILON) {
            return false;
        }
        Vector3f x = new Vector3f(matrix.m00(), matrix.m10(), matrix.m20());
        Vector3f y = new Vector3f(matrix.m01(), matrix.m11(), matrix.m21());
        Vector3f z = new Vector3f(matrix.m02(), matrix.m12(), matrix.m22());
        float x2 = x.lengthSquared();
        float y2 = y.lengthSquared();
        float z2 = z.lengthSquared();
        if (!Float.isFinite(x2) || !Float.isFinite(y2) || !Float.isFinite(z2)) {
            return false;
        }
        if (!(x2 > NONZERO_SCALE_SQUARED) || !(y2 > NONZERO_SCALE_SQUARED)
                || !(z2 > NONZERO_SCALE_SQUARED)) {
            return false;
        }
        float scaleSquared = x2;
        float tolerance = GEOMETRY_EPSILON * scaleSquared;
        if (Math.abs(y2 - scaleSquared) > tolerance || Math.abs(z2 - scaleSquared) > tolerance) {
            return false;
        }
        if (Math.abs(x.dot(y)) > tolerance || Math.abs(x.dot(z)) > tolerance || Math.abs(y.dot(z)) > tolerance) {
            return false;
        }
        float determinant = x.dot(new Vector3f(y).cross(z));
        return Float.isFinite(determinant) && determinant > 0f;
    }

    private static float nearestBranch(float q, float seed) {
        if (!Float.isFinite(seed)) {
            return q;
        }
        double turns = Math.rint(((double) seed - q) / TWO_PI);
        return (float) (q + turns * TWO_PI);
    }

    private static boolean isUnit(Vector3f vector) {
        return vector.isFinite() && Math.abs(vector.lengthSquared() - 1f) <= 1.0e-5f;
    }
}
