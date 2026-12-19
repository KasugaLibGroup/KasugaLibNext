package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Immutable root timeline state represented by a plan or installed by a commit.
 *
 * @param previousTime previous logical timeline time in seconds
 * @param currentTime current logical timeline time in seconds
 * @param accumulatorSeconds unconsumed advance time in seconds
 * @param paused whether future advance plans leave the timeline unchanged
 * @param closed whether the timeline rejects further planning and commits
 */
public record RootTimelineSnapshot(
        double previousTime,
        double currentTime,
        double accumulatorSeconds,
        boolean paused,
        boolean closed
) {

    /**
     * Creates a snapshot with the supplied flags and times.
     *
     * @throws IllegalArgumentException if any time value is not finite or is negative
     */
    public RootTimelineSnapshot {
        if (!Double.isFinite(previousTime) || !Double.isFinite(currentTime)
                || !Double.isFinite(accumulatorSeconds)) {
            throw new IllegalArgumentException("timeline values must be finite");
        }
        if (previousTime < 0.0 || currentTime < 0.0 || accumulatorSeconds < 0.0) {
            throw new IllegalArgumentException("timeline values must be non-negative");
        }
    }
}
