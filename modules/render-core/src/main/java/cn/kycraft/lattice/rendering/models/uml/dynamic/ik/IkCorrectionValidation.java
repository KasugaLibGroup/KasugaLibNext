package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/**
 * 候选/历史 IK correction 的合法性判断。correction 必须是有限刚体变换：
 * 基向量必须单位正交且无反射；平移通道由关节授权，authored 原点/scale 始终由 baseLocal 拥有。
 * LEGACY_EULER 额外检查硬限位。
 */
final class IkCorrectionValidation {

    private static final float MATRIX_EPSILON = 1.0e-5f;
    private static final float EULER_EPSILON = 1.0e-3f;

    private IkCorrectionValidation() {
    }

    /** 单位：无。有限、仿射、平移为零、单位正交且无反射，normal 也有限。 */
    static boolean isRotationOnlyFinite(Transform correction) {
        return isRigidFinite(correction) && Math.abs(correction.transform().m30()) <= MATRIX_EPSILON
                && Math.abs(correction.transform().m31()) <= MATRIX_EPSILON
                && Math.abs(correction.transform().m32()) <= MATRIX_EPSILON;
    }

    /** Finite proper rigid correction; translation is authorized separately by the joint model. */
    static boolean isRigidFinite(Transform correction) {
        if (correction == null || !isFinite(correction)) {
            return false;
        }
        Matrix4f matrix = correction.transform();
        if (Math.abs(matrix.m03()) > MATRIX_EPSILON
                || Math.abs(matrix.m13()) > MATRIX_EPSILON
                || Math.abs(matrix.m23()) > MATRIX_EPSILON
                || Math.abs(matrix.m33() - 1f) > MATRIX_EPSILON) {
            return false;
        }
        Vector3f x = new Vector3f(matrix.m00(), matrix.m10(), matrix.m20());
        Vector3f y = new Vector3f(matrix.m01(), matrix.m11(), matrix.m21());
        Vector3f z = new Vector3f(matrix.m02(), matrix.m12(), matrix.m22());
        if (Math.abs(x.lengthSquared() - 1f) > 1.0e-4f
                || Math.abs(y.lengthSquared() - 1f) > 1.0e-4f
                || Math.abs(z.lengthSquared() - 1f) > 1.0e-4f) {
            return false;
        }
        if (Math.abs(x.dot(y)) > 1.0e-4f
                || Math.abs(x.dot(z)) > 1.0e-4f
                || Math.abs(y.dot(z)) > 1.0e-4f) {
            return false;
        }
        return x.dot(new Vector3f(y).cross(z)) > 0f;
    }

    /** 单位：无。FIXED 不接受 correction 写入。 */
    static boolean acceptsCorrection(JointDefinition joint) {
        return joint != null && joint.resolveDof().kind() != ResolvedJointDof.DofKind.FIXED;
    }

    /** 单位：无。变换矩阵与 normal 缓存都必须有限。 */
    static boolean isFinite(Transform transform) {
        return transform != null
                && transform.transform().isFinite()
                && transform.normal().isFinite();
    }

    /**
     * 单位：无。最终局部旋转只能绕声明的 hinge 轴；偏离轴的姿态不是该 DOF 可写通道。
     */
    static boolean isPureHingeRotation(HingeJointModel model, Quaternionf finalLocalRotation, float seed) {
        return model != null && finalLocalRotation != null && model.isPureLocalRotation(finalLocalRotation, seed);
    }

    /**
     * 单位：radian。最终局部旋转必须在声明的 hinge [min, max] 内；2*pi 等价角先按 seed 选支，
     * 不会把合法的 q+2*pi 误判越界。
     */
    static boolean withinHingeLimits(HingeJointModel model, Quaternionf finalLocalRotation, float seed) {
        return model != null && finalLocalRotation != null && model.isLegalLocalRotation(finalLocalRotation, seed);
    }

    /** 单位：无。COMPOSE 下 baseLocal 与 correction 的旋转复合结果。平移通道另行校验，scale 由 base 保留。 */
    static Quaternionf finalLocalRotation(Transform baseLocal, Transform correction) {
        return new Quaternionf(baseLocal.getRotation())
                .mul(correction.getRotation())
                .normalize();
    }

    /** 单位：radian。LEGACY_EULER 的 correction 必须落在声明盒内（provider clamp 后允许 1e-3 误差）。 */
    static boolean withinLegacyEuler(Transform correction, JointDefinition joint) {
        if (joint.type() != JointType.LEGACY_EULER) {
            return true;
        }
        float[] min = joint.legacyEulerMin();
        float[] max = joint.legacyEulerMax();
        if (min == null || max == null || min.length != 3 || max.length != 3) {
            return true;
        }
        Vector3f euler = correction.getRotation().getEulerAnglesXYZ(new Vector3f());
        return euler.x >= min[0] - EULER_EPSILON && euler.x <= max[0] + EULER_EPSILON
                && euler.y >= min[1] - EULER_EPSILON && euler.y <= max[1] + EULER_EPSILON
                && euler.z >= min[2] - EULER_EPSILON && euler.z <= max[2] + EULER_EPSILON;
    }
}
