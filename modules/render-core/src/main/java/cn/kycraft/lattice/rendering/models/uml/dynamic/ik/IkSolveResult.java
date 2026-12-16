package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

/**
 * 一条链一次 evaluate 的最终结果。残差针对实际提交/复用姿态和本次目标重新计算；optional 为空
 * 只用于 DISABLED/NO_TARGET/UNSUPPORTED 等无任务状态，不用 NaN 伪装缺失。
 * iterationsUsed 是 adapter 外层 pass，workUnitsReserved 是预算预留，两者不混用。
 */
public record IkSolveResult(
        /** 单位：block。位置残差；存在时有限且非负。 */
        OptionalDouble positionResidualBlocks,
        /** 单位：radian。朝向残差；存在时有限且非负。 */
        OptionalDouble orientationResidualRadians,
        /** 单位：次。adapter 实际外层 pass。 */
        int iterationsUsed,
        /** 单位：work unit。本次累计保守预留。 */
        int workUnitsReserved,
        /** 单位：无。最终状态；SATISFIED 必须在实际姿态上通过激活容差。 */
        IkSolveStatus status,
        /** 单位：无。本次 evaluate 对宿主姿态的处理方式。 */
        IkPoseDisposition poseDisposition,
        /** 单位：无。不可变诊断列表。 */
        List<IkDiagnostic> diagnostics) {

    public IkSolveResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(poseDisposition, "poseDisposition");
        requireResidual(positionResidualBlocks, "positionResidualBlocks");
        requireResidual(orientationResidualRadians, "orientationResidualRadians");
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
        if (isNoTask(status) && (positionResidualBlocks.isPresent() || orientationResidualRadians.isPresent())) {
            throw new IllegalArgumentException(status + " must not carry task residuals");
        }
    }

    /** 单位：无。无任务状态的空残差结果。 */
    public static IkSolveResult noTask(IkSolveStatus status, IkPoseDisposition disposition,
            List<IkDiagnostic> diagnostics) {
        return new IkSolveResult(OptionalDouble.empty(), OptionalDouble.empty(), 0, 0,
                status, disposition, diagnostics);
    }

    private static boolean isNoTask(IkSolveStatus status) {
        return status == IkSolveStatus.DISABLED
                || status == IkSolveStatus.NO_TARGET
                || status == IkSolveStatus.UNSUPPORTED
                || status == IkSolveStatus.INVALID_INPUT;
    }

    private static void requireResidual(OptionalDouble residual, String name) {
        if (residual == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        if (residual.isPresent() && (!Double.isFinite(residual.getAsDouble()) || residual.getAsDouble() < 0d)) {
            throw new IllegalArgumentException(name + " must be finite and non-negative when present");
        }
    }
}
