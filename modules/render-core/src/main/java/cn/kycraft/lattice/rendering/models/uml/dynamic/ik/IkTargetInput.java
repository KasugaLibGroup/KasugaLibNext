package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 求解空间中的运行时目标输入。pose 为 block/radian，mask 与 weights 必须是已解析的值；
 * 由定义构造外部输入时用 {@link #fromTarget(IkPose, TargetDefinition)} 复用定义默认值。
 */
public record IkTargetInput(
        /** 单位：position block、orientation 单位 quaternion。求解空间 pose，不含 Bone。 */
        IkPose pose,
        /** 单位：无。本输入的通道 mask；与 weights 一起至少激活一个正权重分量。 */
        IkTaskMask mask,
        /** 单位：无量纲。本输入的通道权重，必须有限非负。 */
        IkTaskWeights weights) {

    public IkTargetInput {
        if (pose == null) {
            throw new IllegalArgumentException("target input pose must not be null");
        }
        if (mask == null) {
            throw new IllegalArgumentException("target input mask must not be null");
        }
        if (weights == null) {
            throw new IllegalArgumentException("target input weights must not be null");
        }
    }

    /**
     * 单位：block/radian。用 definition 中解析后的 mask/weights 补齐运行时输入；
     * 目标本身仍由调用方给出求解空间 pose。
     */
    public static IkTargetInput fromTarget(IkPose pose, TargetDefinition target) {
        if (target == null) {
            throw new IllegalArgumentException("target definition must not be null");
        }
        return new IkTargetInput(pose, target.mask(), target.weights());
    }
}
