package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标来源与任务要求；字段按 block/radian/无量纲表示，构造后不变、可跨模型共享、不含 Bone，
 * 绑定后不得回改。mask/weights 缺省值由 mode 决定，source 字段组合由 sourceKind 决定。
 */
public record TargetDefinition(
        /** 单位：无。非空唯一 target ID；定义不存目标实例状态。 */
        String id,
        /** 单位：position 用 block，pose orientation 用 radian；决定 mask/weights 默认值。 */
        TargetMode mode,
        /** 单位：无。标记 BONE、CONSTANT 或 EXTERNAL，不携带 Skeleton。 */
        SourceKind sourceKind,
        /** 单位：无。仅 BONE 必须有已声明 role；不允许模型名或路径。 */
        String sourceRole,
        /** 单位：position block、orientation 单位 quaternion；BONE 来源偏移默认 identity。 */
        IkPose sourceOffset,
        /** 单位：position block、orientation 单位 quaternion；仅 CONSTANT 来源必填。 */
        IkPose constantPose,
        /** 单位：position block、orientation 单位 quaternion；仅 EXTERNAL 可选 fallback。 */
        IkPose fallbackPose,
        /** 单位：无。按 mode 默认 xyz 或六维 mask；至少一个正权重激活分量。 */
        IkTaskMask mask,
        /** 单位：无量纲非负有限值；position 默认 1，pose orientation 默认 1。 */
        IkTaskWeights weights) {

    public TargetDefinition {
        id = IkValidation.requireIdentifier(id, "target.id");
        if (mode == null) {
            throw new IllegalArgumentException("target.mode must not be null");
        }
        if (sourceKind == null) {
            throw new IllegalArgumentException("target.sourceKind must not be null");
        }
        sourceOffset = sourceOffset == null ? IkPose.identity() : sourceOffset;
        mask = mask == null ? IkTaskMask.forMode(mode) : mask;
        weights = weights == null ? IkTaskWeights.forMode(mode) : weights;
        /** 单位：无量纲。至少有一个被 mask 激活且正权重的分量。 */
        if (!IkValidation.hasActiveComponent(mask, weights)) {
            throw new IllegalArgumentException("target must activate a positive-weight component");
        }
        switch (sourceKind) {
            case BONE -> {
                /** 单位：无。BONE 必须有 role，不能携带 constant/fallback。 */
                if (sourceRole == null || constantPose != null || fallbackPose != null) {
                    throw new IllegalArgumentException("invalid BONE target source fields");
                }
                sourceRole = IkValidation.requireIdentifier(sourceRole, "target.sourceRole");
            }
            case CONSTANT -> {
                /** 单位：block/radian。CONSTANT 必须有 constantPose 且不能携带 role/fallback/偏移。 */
                if (sourceRole != null || constantPose == null || fallbackPose != null
                        || !IkValidation.isIdentity(sourceOffset)) {
                    throw new IllegalArgumentException("invalid CONSTANT target source fields");
                }
            }
            case EXTERNAL -> {
                /** 单位：block/radian。EXTERNAL 不带 role/constant，fallbackPose 可选。 */
                if (sourceRole != null || constantPose != null || !IkValidation.isIdentity(sourceOffset)) {
                    throw new IllegalArgumentException("invalid EXTERNAL target source fields");
                }
            }
        }
    }
}
