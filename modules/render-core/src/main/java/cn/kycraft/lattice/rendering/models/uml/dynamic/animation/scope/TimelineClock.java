package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/** Mutable clock view shared by logical evaluators and their external-timeline observer. */
public final class TimelineClock {

    private volatile float duration;
    private volatile boolean loop;

    /**
     * Creates a clock configuration without holding elapsed time.
     *
     * @param duration finite, non-negative duration in seconds
     * @param loop whether consumers should wrap source sampling
     */
    public TimelineClock(float duration, boolean loop) {
        configure(duration, loop);
    }

    /**
     * Updates the two clock properties. Each is published separately; this is not an atomic pair snapshot.
     *
     * @param nextDuration finite, non-negative duration in seconds
     * @param nextLoop whether consumers should wrap source sampling
     * @throws IllegalArgumentException if the duration is negative or not finite
     */
    public void configure(float nextDuration, boolean nextLoop) {
        if (!Float.isFinite(nextDuration) || nextDuration < 0.0f) {
            throw new IllegalArgumentException("duration must be finite and non-negative");
        }
        duration = nextDuration;
        loop = nextLoop;
    }

    /**
     * Returns the current duration in seconds.
     */
    public float duration() {
        return duration;
    }

    /**
     * Returns whether the clock is configured to loop.
     */
    public boolean loop() {
        return loop;
    }
}
