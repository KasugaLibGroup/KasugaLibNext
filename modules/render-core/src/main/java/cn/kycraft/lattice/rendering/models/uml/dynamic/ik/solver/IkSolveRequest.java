package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * 一次链求解的不可变输入视图：已绑定链、求解空间目标、算法设置与显式预算。
 * 目标已按 frame-chain → frame-target → persistent-chain → persistent-target → 定义 source
 * 的优先级解析，mask/weights 是本次请求的规范化值。
 */
public record IkSolveRequest(
        /** 单位：无。本次求解的已绑定链，含 root/link/effector 与有效 ID。 */
        BoundIkChain chain,
        /** 单位：block/radian。求解空间目标与任务 mask/weights。 */
        IkTargetInput target,
        /** 单位：block/radian。该链的不可变 solver 设置。 */
        SolverSettings settings,
        /** 单位：work unit。本次调用允许预留的总预算，非负。 */
        int workBudget) {

    public IkSolveRequest {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(settings, "settings");
        if (workBudget < 0) {
            throw new IllegalArgumentException("workBudget must be non-negative");
        }
    }

    /** 单位：无。该链的有效 ID，便于诊断。 */
    public String chainId() {
        return chain.id();
    }
}
