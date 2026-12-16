package cn.kycraft.lattice.scripting.game.client;

import java.util.ArrayDeque;
import java.util.Deque;

/** Render-thread budget for all script frame subscriptions in one client. */
final class FrameReadbackBudget {
    static final int PIXELS_PER_SECOND = 4_194_304;
    private static final long SECOND = 1_000_000_000L;

    private final Deque<Readback> reads = new ArrayDeque<>();
    private int usedPixels;
    private long nextRead;

    boolean tryAcquire(long now, int pixels) {
        while (!reads.isEmpty() && now - reads.getFirst().time() >= SECOND) {
            usedPixels -= reads.removeFirst().pixels();
        }
        if (pixels <= 0 || pixels > PIXELS_PER_SECOND - usedPixels) return false;
        if (!reads.isEmpty() && now - nextRead < 0) return false;

        reads.addLast(new Readback(now, pixels));
        usedPixels += pixels;
        nextRead = now + (pixels * SECOND + PIXELS_PER_SECOND - 1) / PIXELS_PER_SECOND;
        return true;
    }

    private record Readback(long time, int pixels) {}
}
