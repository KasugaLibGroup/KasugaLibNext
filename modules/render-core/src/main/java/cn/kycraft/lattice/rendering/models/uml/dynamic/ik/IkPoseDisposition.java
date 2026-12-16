package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 本次 evaluate 对宿主最终姿态的处理方式。结果总是针对实际提交/复用的姿态重算残差。
 */
public enum IkPoseDisposition {
    /** 候选通过校验并达到当前目标，已提交。 */
    APPLIED_CANDIDATE,
    /** 本次失败，复用上次已提交且当前仍合法的 correction。 */
    REUSED_PREVIOUS,
    /** 没有合法历史解，使用当前 base 的合法投影（identity correction）。 */
    PROJECTED_BASE,
    /** 未改动宿主姿态（无任务、不支持或提交失败后成功恢复）。 */
    UNCHANGED,
    /** 输出写入失败且无法读出/恢复实际宿主姿态；结果残差为空并带诊断。 */
    OUTPUT_UNCERTAIN
}
