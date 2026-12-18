package cn.kycraft.lattice.rendering.output.camera;

/** Monotonic per-view clock. Zero Hz preserves exact host-frame delivery. */
public final class CameraCadence {
    private final int phase;
    private long next;
    private boolean started;

    public CameraCadence(int ordinal) {
        // Bit reversal spaces successively registered cameras by 1/2, 1/4, 3/4, ...
        phase = Integer.reverse(ordinal) >>> 16;
    }

    public void reset() {
        started = false;
    }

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
