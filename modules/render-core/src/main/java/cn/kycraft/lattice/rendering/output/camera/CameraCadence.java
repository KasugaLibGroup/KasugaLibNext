package cn.kycraft.lattice.rendering.output.camera;

/** Monotonic per-view clock. Zero Hz preserves exact host-frame delivery. */
public final class CameraCadence {
    private final int phase;
    private long next;
    private boolean started;

    /**
     * Creates a clock with its initial phase derived from a view's ordinal.
     *
     * @param ordinal view ordinal used to stagger the first frame of rate-limited views
     */
    public CameraCadence(int ordinal) {
        // Bit reversal spaces successively registered cameras by 1/2, 1/4, 3/4, ...
        phase = Integer.reverse(ordinal) >>> 16;
    }

    /**
     * Restarts the rate-limited schedule on its next check, with the same phase.
     */
    public void reset() {
        started = false;
    }

    /**
     * Checks and consumes a frame slot. A late check skips missed slots instead of replaying them.
     * Zero rate delivers every host frame without updating the rate-limited schedule.
     *
     * @param now timestamp in monotonic nanoseconds
     * @param framesPerSecond desired rate from zero through 1,000,000,000
     * @return whether to render on this host frame
     */
    public boolean due(long now, int framesPerSecond) {
        if (framesPerSecond == 0) return true;
        long interval = 1_000_000_000L / framesPerSecond;
        if (!started) {
            started = true;
            next = now + interval * phase / 65536;
        }
        long late = now - next;
        if (late < 0) return false;
        // Retain fractional time across frames, but never replay missed frames after a stall.
        next = now + interval - late % interval;
        return true;
    }
}
