package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 候选姿态的只读访问。所有 read 方法把结果写入调用方提供的 destination 并返回它；
 * 不得暴露内部可变 Transform、Bone.transform、共享 Skeleton 或公开可变 map。
 *
 * <p>absolute 是候选 scratch 刷新后的求解空间绝对姿态；baseLocal/bindLocal/correction 是本步
 * 冻结输入或候选 correction 的防御副本。</p>
 */
public interface IkPoseAccess {

    /** 单位：block/radian。候选 scratch 的求解空间绝对姿态。 */
    Transform readAbsolute(Bone bone, Transform destination);

    /** 单位：block/radian。本步 authored/animation 局部姿态。 */
    Transform readBaseLocal(Bone bone, Transform destination);

    /** 单位：block/radian。骨架 bind 局部姿态。 */
    Transform readBindLocal(Bone bone, Transform destination);

    /** 单位：block/radian。候选中的局部 IK correction。 */
    Transform readCorrection(Bone bone, Transform destination);
}
