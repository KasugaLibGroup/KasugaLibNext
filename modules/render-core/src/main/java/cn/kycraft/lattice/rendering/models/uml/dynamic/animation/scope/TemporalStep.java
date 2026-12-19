package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * One immutable logical time transition produced by a root timeline plan.
 *
 * @param previousTime previous timeline time in seconds
 * @param currentTime new timeline time in seconds
 * @param deltaSeconds signed logical time change in seconds; it may be negative for a backward seek
 * @param cause operation that produced this step
 * @param discontinuity whether this step is continuous, a seek, or a control transition
 */
public record TemporalStep(
        double previousTime,
        double currentTime,
        double deltaSeconds,
        ScopeAdvanceCause cause,
        TemporalDiscontinuity discontinuity
) {

    /**
     * Creates a step. The three time values are accepted independently; construction does
     * not check that the delta equals the difference between the endpoints.
     *
     * @throws IllegalArgumentException if any time value is not finite
     * @throws NullPointerException if the cause or discontinuity is null
     */
    public TemporalStep {
        if (!Double.isFinite(previousTime) || !Double.isFinite(currentTime)
                || !Double.isFinite(deltaSeconds)) {
            throw new IllegalArgumentException("temporal values must be finite");
        }
        Objects.requireNonNull(cause, "cause");
        Objects.requireNonNull(discontinuity, "discontinuity");
    }
}
