package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

/**
 * 后端的一次尝试结果：状态、外层步数与预算预留、不可变诊断。它不包含姿态提交；
 * runtime 校验候选 scratch 后才决定是否写回宿主。
 */
public record IkSolveAttempt(
        /** 单位：无。后端认为的结果状态；runtime 会重新量测实际提交姿态。 */
        IkSolveStatus status,
        /** 单位：次。adapter 实际执行的外层 pass（不把库内层上限伪报为实际次数）。 */
        int iterationsUsed,
        /** 单位：work unit。启动每一步之前保守预留并累计的工作量。 */
        int workUnitsReserved,
        /** 单位：无。不可变诊断列表，元素非 null。 */
        List<IkDiagnostic> diagnostics) {

    public IkSolveAttempt {
        Objects.requireNonNull(status, "status");
        if (iterationsUsed < 0) {
            throw new IllegalArgumentException("iterationsUsed must be non-negative");
        }
        if (workUnitsReserved < 0) {
            throw new IllegalArgumentException("workUnitsReserved must be non-negative");
        }
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        for (IkDiagnostic diagnostic : diagnostics) {
            if (diagnostic == null) {
                throw new IllegalArgumentException("diagnostics must not contain null elements");
            }
        }
    }

    /** 单位：无。无诊断的单状态尝试。 */
    public static IkSolveAttempt of(IkSolveStatus status) {
        return new IkSolveAttempt(status, 0, 0, List.of());
    }

    /** 单位：无。带一条诊断的单状态尝试。 */
    public static IkSolveAttempt of(IkSolveStatus status, IkDiagnostic diagnostic) {
        List<IkDiagnostic> diagnostics = new ArrayList<>(1);
        diagnostics.add(Objects.requireNonNull(diagnostic, "diagnostic"));
        return new IkSolveAttempt(status, 0, 0, diagnostics);
    }
}
