package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import org.jetbrains.annotations.Nullable;

/**
 * Result of one host tick submission.
 *
 * <p>{@code advanced} means at least one logical step committed and can be true together with
 * {@code aborted} when a post-commit writeback or visual boundary failed.
 * @param state session state at the end of the submission
 * @param advanced whether at least one logical step committed
 * @param revision current scope revision, including any step committed before a failure
 * @param aborted whether the submission encountered a step or post-commit failure
 * @param failure recorded runtime exception, if present; null does not imply that a step ran
 */
public record ProxyTickOutcome(
        ProxyLifecycleState state,
        boolean advanced,
        long revision,
        boolean aborted,
        @Nullable RuntimeException failure
) {

    /**
     * Creates an outcome without treating a skipped tick as a failure.
     * @throws NullPointerException if the state is null
     * @throws IllegalArgumentException if a failure is supplied with {@code aborted == false}
     */
    public ProxyTickOutcome {
        state = java.util.Objects.requireNonNull(state, "state");
        if (!aborted && failure != null) {
            throw new IllegalArgumentException("a successful tick cannot carry a failure");
        }
    }
}
