package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 一次链求解的最终状态。未收敛不统一叫 UNREACHABLE：只有能证明不可达时才能另行补充诊断。
 */
public enum IkSolveStatus {
    /** 全部激活残差都在实际提交/复用姿态上通过对应容差。 */
    SATISFIED,
    /** 链被显式禁用；无任务残差，correction 回到 authored base。 */
    DISABLED,
    /** 本步没有可用目标（例如无 fallback 的 EXTERNAL 来源）；无任务残差。 */
    NO_TARGET,
    /** 请求或 provider 能力不支持；不做静默降级。 */
    UNSUPPORTED,
    /** 请求本身非法（mask/weights 无激活分量等）。 */
    INVALID_INPUT,
    /** 后端已停止改进，但当前姿态未达到容差。 */
    STALLED,
    /** 预算在开始下一步前耗尽。 */
    BUDGET_EXHAUSTED,
    /** 后端抛异常或提交了非法候选。 */
    BACKEND_ERROR,
    /** 既没有有效历史解，也无法得到合法投影 base。 */
    NO_VALID_POSE
}
