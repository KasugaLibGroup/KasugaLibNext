package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标通道权重。权重只影响优化目标，不能把激活通道的大残差被另一个小残差抵消后报成功。
 * 构造后不可变。
 */
public record IkTaskWeights(
        /** 单位：无量纲。position 权重，必须有限非负。 */
        float position,
        /** 单位：无量纲。orientation 权重，必须有限非负。 */
        float orientation) {

    public IkTaskWeights {
        /** 单位：无量纲；两项必须有限非负，record 构造后不可变。 */
        if (!Float.isFinite(position) || position < 0f
                || !Float.isFinite(orientation) || orientation < 0f) {
            throw new IllegalArgumentException("task weights must be finite and non-negative");
        }
    }

    /**
     * 单位：无。POSE 默认为 (1, 1)；POSITION/LEGACY_DIRECTION 默认为 (1, 0)。
     */
    public static IkTaskWeights forMode(TargetMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("task weights mode must not be null");
        }
        return mode == TargetMode.POSE
                ? new IkTaskWeights(1f, 1f)
                : new IkTaskWeights(1f, 0f);
    }
}
