package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * One platform-neutral time submission to an animation scope.
 *
 * @param rawDeltaSeconds finite non-negative elapsed host time in seconds, before catch-up policy
 * @param cause reason the host submitted the advance
 */
public record ScopeAdvance(double rawDeltaSeconds, ScopeAdvanceCause cause) {

    /**
     * Creates an advance request without generating any logical steps.
     *
     * @throws IllegalArgumentException if the raw delta is non-finite or negative
     * @throws NullPointerException if the cause is null
     */
    public ScopeAdvance {
        if (!Double.isFinite(rawDeltaSeconds) || rawDeltaSeconds < 0.0) {
            throw new IllegalArgumentException("rawDeltaSeconds must be finite and non-negative");
        }
        Objects.requireNonNull(cause, "cause");
    }
}
