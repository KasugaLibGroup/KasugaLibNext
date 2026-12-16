package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 稳定的 SO(3) 旋转误差数学，供 runtime 残差测量与 DLS 求解器共用。
 *
 * <p>{@code rotationVector(goal, current)} 返回最短旋转 {@code Log(goal * inverse(current))}。
 * 与直接使用相对四元数标量部 {@code w} 的 acos/sqrt(1-w*w) 不同，这里用向量部长度与
 * {@code atan2} 求半角：float 下标量部在约 2e-4 rad 以内会舍入为 1.0f，但向量部仍保留
 * 真实量级，因此小角度残差不会被吞掉；q/-q 先选短支，π 附近也保持有限。</p>
 */
public final class IkSo3 {

    private static final double ZERO_VECTOR = 1.0e-12d;
    private static final float NONZERO_QUATERNION = 1.0e-12f;

    private IkSo3() {
    }

    /**
     * 单位：radian。写入 {@code goal * inverse(current)} 的最短旋转向量并返回 destination。
     * 参数为 null、非有限或不可归一化（零长度）时抛出 {@link IllegalArgumentException}，
     * 不返回 NaN 伪装缺失。
     */
    public static Vector3f rotationVector(Quaternionf goal, Quaternionf current, Vector3f destination) {
        requirePresent(goal, "goal");
        requirePresent(current, "current");
        requirePresent(destination, "destination");
        requireUsable(goal, "goal");
        requireUsable(current, "current");
        Quaternionf relative = new Quaternionf(goal).mul(new Quaternionf(current).conjugate());
        if (!relative.isFinite() || !(relative.lengthSquared() > NONZERO_QUATERNION)) {
            throw new IllegalArgumentException("rotation difference is not a usable quaternion");
        }
        relative.normalize();
        if (relative.w < 0f) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        double vectorLength = Math.sqrt((double) relative.x * relative.x
                + (double) relative.y * relative.y + (double) relative.z * relative.z);
        if (vectorLength < ZERO_VECTOR) {
            return destination.set(0f, 0f, 0f);
        }
        double angle = 2d * Math.atan2(vectorLength, Math.abs((double) relative.w));
        double factor = angle / vectorLength;
        return destination.set((float) (relative.x * factor), (float) (relative.y * factor),
                (float) (relative.z * factor));
    }

    /** 单位：radian。最短旋转角，内部复用 {@link #rotationVector}。 */
    public static double angle(Quaternionf goal, Quaternionf current) {
        return rotationVector(goal, current, new Vector3f()).length();
    }

    private static void requirePresent(Object value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
    }

    private static void requireUsable(Quaternionf quaternion, String name) {
        if (!quaternion.isFinite() || !(quaternion.lengthSquared() > NONZERO_QUATERNION)) {
            throw new IllegalArgumentException(name + " must be a finite, non-zero quaternion");
        }
    }
}
