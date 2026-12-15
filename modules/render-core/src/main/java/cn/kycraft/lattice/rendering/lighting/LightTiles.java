package cn.kycraft.lattice.rendering.lighting;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.joml.Matrix4fc;

/**
 * Conservative screen bins for the packed lights. Entries retain collection order.
 * Zero extra bytes selects direct iteration for small, dense or oversized lists.
 */
public final class LightTiles {
    public static final int TILE_SIZE = 64;
    private static final int MIN_LIGHTS = 8;
    private int[] bounds = new int[0];
    private int[] counts = new int[0];
    private int[] offsets = new int[0];
    private int columns;
    private int tiles;
    private int indices;

    /** Read camera-relative light records before the tile suffix is appended. */
    public int prepare(ByteBuffer data, int lights, Matrix4fc clip, int width, int height, int maxTexels) {
        if (lights < MIN_LIGHTS && !hasVolume(data, lights)) return 0;
        columns = Math.ceilDiv(width, TILE_SIZE);
        int rows = Math.ceilDiv(height, TILE_SIZE);
        tiles = Math.multiplyExact(columns, rows);
        int available = maxTexels - lights * 5 - tiles;
        if (available <= 0) return 0;
        if (bounds.length < lights * 4) bounds = new int[lights * 4];
        if (counts.length < tiles) {
            counts = new int[tiles];
            offsets = new int[tiles];
        }
        Arrays.fill(counts, 0, tiles, 0);
        indices = 0;
        long limit = Math.min(1L << 24, Math.min(4L * available, (long) tiles * lights * 3 / 4));
        for (int i = 0; i < lights; i++) {
            int b = i * 4;
            project(data, i * LightBuffer.BYTES_PER_LIGHT, clip, width, height, b);
            int size = (bounds[b + 2] - bounds[b]) * (bounds[b + 3] - bounds[b + 1]);
            if (indices + (long) size > limit) return 0;
            indices += size;
            for (int y = bounds[b + 1]; y < bounds[b + 3]; y++) {
                for (int x = bounds[b]; x < bounds[b + 2]; x++) counts[y * columns + x]++;
            }
        }
        return (tiles + Math.ceilDiv(indices, 4)) * 16;
    }

    // Even a single local volume incurs ray/sphere tests across the whole frame.
    private static boolean hasVolume(ByteBuffer data, int lights) {
        for (int i = 0; i < lights; i++) {
            int settings = i * LightBuffer.BYTES_PER_LIGHT + 64;
            if (data.getFloat(settings) == LightSource.Type.VOLUMETRIC.ordinal()
                    && data.getFloat(settings + 8) > 0) return true;
        }
        return false;
    }

    /** One RGBA32F header per tile followed by four light indices per texel. */
    public void append(ByteBuffer data, int lights) {
        int start = 0;
        for (int i = 0; i < tiles; i++) {
            offsets[i] = start;
            data.putFloat(start).putFloat(counts[i]).putLong(0);
            start += counts[i];
        }
        int base = data.position();
        for (int i = 0; i < lights; i++) {
            int b = i * 4;
            for (int y = bounds[b + 1]; y < bounds[b + 3]; y++) {
                for (int x = bounds[b]; x < bounds[b + 2]; x++) {
                    data.putFloat(base + 4 * offsets[y * columns + x]++, i);
                }
            }
        }
        data.position(base + indices * 4);
        while ((data.position() & 15) != 0) data.putFloat(0);
    }

    private void project(ByteBuffer data, int base, Matrix4fc m, int width, int height, int b) {
        float x = data.getFloat(base);
        float y = data.getFloat(base + 4);
        float z = data.getFloat(base + 8);
        float radius = data.getFloat(base + 12);
        if (data.getFloat(base + 64) == LightSource.Type.AREA.ordinal()) {
            // Triangle inequality is valid even for sheared or reflected panels.
            radius += axisLength(data, base + 32) + axisLength(data, base + 48);
        }
        float w = m.m03() * x + m.m13() * y + m.m23() * z + m.m33();
        float dw = radius * length(m.m03(), m.m13(), m.m23());
        if (!(w > dw)) {
            // The sphere reaches the eye plane. Never divide across w = 0.
            bounds[b] = bounds[b + 1] = 0;
            bounds[b + 2] = columns;
            bounds[b + 3] = tiles / columns;
            return;
        }
        float cx = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
        float cy = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
        float dx = radius * length(m.m00(), m.m10(), m.m20());
        float dy = radius * length(m.m01(), m.m11(), m.m21());
        // Independent homogeneous intervals enclose all perspective extrema.
        bounds[b] = lower(cx - dx, w, dw, width);
        bounds[b + 1] = lower(cy - dy, w, dw, height);
        bounds[b + 2] = upper(cx + dx, w, dw, width);
        bounds[b + 3] = upper(cy + dy, w, dw, height);
    }

    private static int lower(float value, float w, float dw, int pixels) {
        float ndc = value / (value < 0 ? w - dw : w + dw);
        return Math.clamp((int) ((ndc + 1) * .5f * pixels - 1), 0, pixels) / TILE_SIZE;
    }

    private static int upper(float value, float w, float dw, int pixels) {
        float ndc = value / (value > 0 ? w - dw : w + dw);
        return Math.ceilDiv(Math.clamp((int) ((ndc + 1) * .5f * pixels + 2), 0, pixels), TILE_SIZE);
    }

    private static float axisLength(ByteBuffer data, int base) {
        return data.getFloat(base + 12) * length(data.getFloat(base), data.getFloat(base + 4), data.getFloat(base + 8));
    }

    private static float length(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
