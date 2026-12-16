package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 候选 correction 的受控写入口。setCorrection 防御复制并校验有限性；refreshFrom 必须刷新受影响
 * 子树及 inheritance 依赖，不允许调用方直接改 Bone.transform、共享 Skeleton 或 physics。
 */
public interface IkPoseWriter {

    /** 单位：block/radian。写入一个 owned Bone 的候选 correction；实现必须防御复制。 */
    void setCorrection(Bone bone, Transform correction);

    /** 单位：无。刷新该 driver 及其所有后代在候选 scratch 中的 FK 绝对姿态。 */
    void refreshFrom(Bone driver);
}
