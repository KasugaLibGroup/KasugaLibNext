package test.kasuga.modelling.demo.nebula;

import org.lwjgl.opengl.GL11;

import java.util.Arrays;
import java.util.Map;

/** Synchronized wall time on frozen smoke-test frames only. Short GL_TIME_ELAPSED
 * queries can report negative durations on the macOS OpenGL driver. */
final class NebulaOpticsProbe {
    private static final int WARMUP = 2;
    private static final int SAMPLES = 11;
    private final long[] bloom = new long[SAMPLES];
    private final long[] resolve = new long[SAMPLES];
    private final long[] total = new long[SAMPLES];
    private long start;
    private long middle;
    private int frame = -WARMUP;

    void begin() {
        if (frame < 0 || complete()) return;
        GL11.glFinish();
        start = System.nanoTime();
    }

    void afterBloom() {
        if (frame < 0 || complete()) return;
        GL11.glFinish();
        middle = System.nanoTime();
    }

    void afterResolve() {
        if (complete()) return;
        if (frame >= 0) {
            GL11.glFinish();
            long end = System.nanoTime();
            bloom[frame] = middle - start;
            resolve[frame] = end - middle;
            total[frame] = end - start;
        }
        frame++;
    }

    boolean complete() { return frame == SAMPLES; }

    Map<String, Number> statistics() {
        if (!complete()) throw new IllegalStateException("Incomplete optics timing");
        return Map.of("samples", SAMPLES, "bloomMedianMs", medianMs(bloom),
                "resolveMedianMs", medianMs(resolve), "totalMedianMs", medianMs(total));
    }

    private static double medianMs(long[] values) {
        Arrays.sort(values);
        return values[SAMPLES / 2] / 1_000_000.0;
    }
}
