package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标任务的通道开关。px/py/pz 为求解空间平移分量，rx/ry/rz 为 SO(3) log 误差分量，
 * 不是 Euler 角轨道开关。至少要有一维被激活并与正权重组合才构成有效任务。
 */
public record IkTaskMask(
        /** 单位：无。position X 分量是否参与求解。 */
        boolean px,
        /** 单位：无。position Y 分量是否参与求解。 */
        boolean py,
        /** 单位：无。position Z 分量是否参与求解。 */
        boolean pz,
        /** 单位：无。orientation X 分量是否参与求解。 */
        boolean rx,
        /** 单位：无。orientation Y 分量是否参与求解。 */
        boolean ry,
        /** 单位：无。orientation Z 分量是否参与求解。 */
        boolean rz) {

    /**
     * 单位：无。POSE 默认六维全激活；POSITION/LEGACY_DIRECTION 默认只激活平移。
     */
    public static IkTaskMask forMode(TargetMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("task mask mode must not be null");
        }
        return mode == TargetMode.POSE
                ? new IkTaskMask(true, true, true, true, true, true)
                : new IkTaskMask(true, true, true, false, false, false);
    }
}
