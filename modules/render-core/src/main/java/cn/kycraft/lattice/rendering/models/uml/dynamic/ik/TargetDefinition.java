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
        /**
         * 单位：position block、orientation 单位 quaternion。CONSTANT 来源必填，位于 IK 骨架根骨骼的父级
         * 静止坐标系（求值时乘 rigToSolve）；BONE 的 constant_channels 使用它时与目标骨使用同一坐标系，
         * 即目标骨父骨的当前求解空间帧（preAbsolute[parent]；目标骨为骨架根时用骨架根父级帧，由
         * preAbsolute[root] 与当前局部姿态还原），仅当 constant_channels 至少一个通道为 true 时必填。
         */
        IkPose constantPose,
        /** 单位：position block、orientation 单位 quaternion；仅 EXTERNAL 可选 fallback。 */
        IkPose fallbackPose,
        /** 单位：无。按 mode 默认 xyz 或六维 mask；至少一个正权重激活分量。 */
        IkTaskMask mask,
        /** 单位：无量纲非负有限值；position 默认 1，pose orientation 默认 1。 */
        IkTaskWeights weights,
        /**
         * 单位：无。仅 BONE（且 mode != LEGACY_DIRECTION）可选的每通道常值来源开关，复用
         * {@link IkTaskMask} 的六通道形状：px/py/pz 为 true 表示该平移轴取值来自
         * {@link #constantPose}() 而非目标骨；rx/ry/rz 必须三者全等（全 true 表示整个朝向来自
         * constantPose，全 false 表示跟随目标骨）。{@link #constantPose}() 在此处按目标骨的父级坐标系
         * 解释（与目标骨自身 position/rotation 的坐标系一致，换算到求解空间时乘目标骨父骨帧
         * preAbsolute[parent]），不套用 rigToSolve。全 false 归一化为 null；与 {@link #mask}()
         * 的“是否参与求解”语义相互独立。
         */
        IkTaskMask constantChannels) {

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
        if (constantChannels != null) {
            if (sourceKind != SourceKind.BONE || mode == TargetMode.LEGACY_DIRECTION) {
                throw new IllegalArgumentException(
                        "constant_channels is only allowed on BONE targets with mode != LEGACY_DIRECTION");
            }
            if (constantChannels.rx() != constantChannels.ry()
                    || constantChannels.rx() != constantChannels.rz()) {
                throw new IllegalArgumentException(
                        "constant_channels rotation channels rx/ry/rz must be all true or all false");
            }
            if (!anyChannel(constantChannels)) {
                constantChannels = null;
            }
        }
        switch (sourceKind) {
            case BONE -> {
                /** 单位：block/radian。BONE 必须有 role、不能携带 fallback；constantPose（目标骨父级帧）与 constantChannels 必须成对出现。 */
                if (sourceRole == null || fallbackPose != null) {
                    throw new IllegalArgumentException("invalid BONE target source fields");
                }
                if (constantChannels != null && constantPose == null) {
                    throw new IllegalArgumentException(
                            "constant_pose is required when any constant_channels entry is true");
                }
                if (constantChannels == null && constantPose != null) {
                    throw new IllegalArgumentException(
                            "constant_pose is only allowed when a constant_channels entry is true");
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

    private static boolean anyChannel(IkTaskMask channels) {
        return channels.px() || channels.py() || channels.pz()
                || channels.rx() || channels.ry() || channels.rz();
    }
}
