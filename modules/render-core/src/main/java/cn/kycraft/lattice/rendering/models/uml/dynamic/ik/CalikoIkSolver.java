package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Deprecated compatibility shell: result record and diagnostics only; execution belongs to IkRuntime. */
@Deprecated
public final class CalikoIkSolver {
    public record SolveResult(float residual, boolean satisfied) {}

    private final Supplier<Map<String, SolveResult>> results;

    private CalikoIkSolver(Supplier<Map<String, SolveResult>> results) {
        this.results = Objects.requireNonNull(results);
    }

    /** Retains the generated SkeletonInstance.getIkSolver() return type without a second solver. */
    public static CalikoIkSolver facade(Supplier<Map<String, SolveResult>> results) {
        return new CalikoIkSolver(results);
    }

    public Map<String, SolveResult> results() { return results.get(); }
}
