package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 定义 record 共用的校验/复制工具。仅做与 Skeleton/Bone 无关的 canonical 不变量检查：
 * 空值、空白标识符、重复项、非有限数值、非单位向量/四元数和形状组合都在这里被拒绝。
 * 所有拒绝路径统一抛 {@link IllegalArgumentException}，避免 required 字段出现未分类的 NPE。
 */
final class IkValidation {

    private IkValidation() {
    }

    /**
     * 单位：无。标识符必须是已解析的稳定字面值；null/空白一律拒绝，避免不可变定义里出现空 ID。
     */
    static String requireIdentifier(String value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /**
     * 单位：无。返回不可变副本；null 集合和 null 元素都按非法输入拒绝，不做静默过滤。
     */
    static <T> List<T> copyNonNull(List<T> values, String name) {
        if (values == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        List<T> copy = new ArrayList<>(values.size());
        for (T value : values) {
            if (value == null) {
                throw new IllegalArgumentException(name + " must not contain null elements");
            }
            copy.add(value);
        }
        return List.copyOf(copy);
    }

    /**
     * 单位：无。标识符列表必须非空元素且唯一；重复会破坏跨模型引用的稳定性。
     */
    static List<String> copyIdentifiers(List<String> values, String name) {
        List<String> copy = copyNonNull(values, name);
        Set<String> unique = new HashSet<>();
        for (String value : copy) {
            requireIdentifier(value, name + " item");
            if (!unique.add(value)) {
                throw new IllegalArgumentException("duplicate " + name + " item: " + value);
            }
        }
        return copy;
    }

    /**
     * 单位：radian/block。数组整体复制；长度为 3 的 legacy 界限另行校验，不在这里截断。
     */
    static float[] copyOptional(float[] values) {
        return values == null ? null : values.clone();
    }

    /**
     * 单位：无量纲。四元数必须有限且单位长，供共享定义中的局部 frame 使用。
     */
    static void requireUnitQuaternion(Quaternionf q, String name) {
        if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w)
                || Math.abs(q.lengthSquared() - 1f) > 1.0e-4f) {
            throw new IllegalArgumentException(name + " must be finite and normalized");
        }
    }

    /**
     * 单位：无量纲。向量非 null、分量有限且长度接近 1。
     */
    static boolean unitVector(Vector3f v) {
        return v != null && Float.isFinite(v.x) && Float.isFinite(v.y) && Float.isFinite(v.z)
                && Math.abs(v.lengthSquared() - 1f) <= 1.0e-4f;
    }

    /**
     * 单位：radian。legacy Euler 界限必须恰有三轴上下界，每轴有限且下界不大于上界。
     */
    static boolean threeOrdered(float[] min, float[] max) {
        if (min == null || max == null || min.length != 3 || max.length != 3) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (!Float.isFinite(min[i]) || !Float.isFinite(max[i]) || min[i] > max[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 单位：radian。legacy composite 类型允许完全省略 Euler 界限，但不可只给一侧。
     */
    static boolean optionalThreeOrdered(float[] min, float[] max) {
        return min == null && max == null || threeOrdered(min, max);
    }

    /**
     * 单位：无。DLS 每个变量尺度都必须可作为正有限缩放因子。
     */
    static boolean allPositiveFinite(float[] values) {
        for (float value : values) {
            if (!Float.isFinite(value) || value <= 0f) {
                return false;
            }
        }
        return true;
    }

    /**
     * 单位：无。机械 joint 默认 BIND 零位，其余类型沿用 INPUT 基准。
     */
    static JointReference defaultReference(JointType type) {
        return switch (type) {
            case HINGE, ROTOR, SWING_TWIST, PRISMATIC -> JointReference.BIND;
            default -> JointReference.INPUT;
        };
    }

    /**
     * 单位：无。至少有一个被 mask 激活且权重为正的分量，否则任务没有可求解目标。
     */
    static boolean hasActiveComponent(IkTaskMask mask, IkTaskWeights weights) {
        return ((mask.px() || mask.py() || mask.pz()) && weights.position() > 0f)
                || ((mask.rx() || mask.ry() || mask.rz()) && weights.orientation() > 0f);
    }

    /**
     * 单位：block/radian。判断 pose 是否为 identity；q 与 -q 同姿态，w 取绝对值。
     */
    static boolean isIdentity(IkPose pose) {
        Vector3f p = pose.position();
        Quaternionf q = pose.orientation();
        return p.x == 0f && p.y == 0f && p.z == 0f
                && q.x == 0f && q.y == 0f && q.z == 0f && Math.abs(q.w) == 1f;
    }
}
