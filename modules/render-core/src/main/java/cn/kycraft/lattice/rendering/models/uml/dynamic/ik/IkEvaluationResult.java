package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 一次 evaluate 的只读结果集合：按有效 chain ID 保存 {@link IkSolveResult}。
 * 不包含资源 revision；结果为不可变副本。
 */
public record IkEvaluationResult(
        /** 单位：无。有效 chain ID → 结果；不可变副本。 */
        Map<String, IkSolveResult> results) {

    public IkEvaluationResult {
        Objects.requireNonNull(results, "results");
        for (Map.Entry<String, IkSolveResult> entry : results.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("results must not contain a null chain id");
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("results must not contain a null result");
            }
        }
        results = Map.copyOf(results);
    }

    /** 单位：无。按有效 chain ID 查找结果。 */
    public Optional<IkSolveResult> result(String chainId) {
        return chainId == null ? Optional.empty() : Optional.ofNullable(results.get(chainId));
    }
}
