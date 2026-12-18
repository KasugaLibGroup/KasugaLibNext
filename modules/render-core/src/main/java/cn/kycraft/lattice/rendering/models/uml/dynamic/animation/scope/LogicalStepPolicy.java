package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Platform-supplied policy for turning raw host deltas into fixed animation logic steps.
 *
 * @param fixedStepSeconds duration of one animation logic step
 * @param maxCatchUpSteps maximum number of steps emitted for one host advance
 */
public record LogicalStepPolicy(double fixedStepSeconds, int maxCatchUpSteps) {

    /**
     * Creates a fixed-step policy.
     *
     * @throws IllegalArgumentException if the step duration is non-finite or not positive,
     *         or if the catch-up limit is not positive
     */
    public LogicalStepPolicy {
        if (!Double.isFinite(fixedStepSeconds) || fixedStepSeconds <= 0.0) {
            throw new IllegalArgumentException("fixedStepSeconds must be finite and positive");
        }
        if (maxCatchUpSteps <= 0) {
            throw new IllegalArgumentException("maxCatchUpSteps must be positive");
        }
    }

    /**
     * Creates a policy for a fixed logical tick length and maximum catch-up count.
     *
     * @param fixedStepSeconds finite positive duration of one step
     * @param maxCatchUpSteps positive maximum number of steps emitted by an advance
     * @return the new fixed-step policy
     * @throws IllegalArgumentException if either argument falls outside its valid range
     */
    public static LogicalStepPolicy fixed(double fixedStepSeconds, int maxCatchUpSteps) {
        return new LogicalStepPolicy(fixedStepSeconds, maxCatchUpSteps);
    }
}
