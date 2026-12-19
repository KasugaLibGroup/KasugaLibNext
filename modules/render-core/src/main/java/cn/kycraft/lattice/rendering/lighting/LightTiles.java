package cn.kycraft.lattice.rendering.lighting;

import java.nio.ByteBuffer;
import java.util.Arrays;
import org.joml.Matrix4fc;

/**
 * Conservative screen bins for the packed lights. Entries retain collection order.
 * Zero extra bytes selects direct iteration for small, dense or oversized lists.
 */
public final class LightTiles {
    /** Width and height of one screen-space light tile in pixels. */
    public static final int TILE_SIZE = 64;
    private static final int MIN_LIGHTS = 8;
    private int[] bounds = new int[0];
    private int[] counts = new int[0];
    private int[] offsets = new int[0];
    private int columns;
    private int tiles;
    private int indices;

    /** Creates a reusable screen-bin calculator. */
    public LightTiles() {}

    /**
     * Calculates conservative screen-space bins for the packed light records.
     *
     * <p>Call this before {@link #append(ByteBuffer, int)}. A return value of zero means
     * the renderer should use direct light iteration and must not append a tile suffix.</p>
     *
     * @param data buffer whose first packed light record starts at index zero
     * @param lights number of consecutive records in {@code data}
     * @param clip camera-relative clip transform
     * @param width framebuffer width in pixels
     * @param height framebuffer height in pixels
     * @param maxTexels maximum number of texture-buffer texels available for records and bins
     * @return bytes required for the tile suffix, or zero when direct iteration is preferred
     * @throws ArithmeticException if the framebuffer tile count overflows an integer
     */
    public int prepare(ByteBuffer data, int lights, Matrix4fc clip, int width, int height, int maxTexels) {
        if (lights < MIN_LIGHTS && !hasVolume(data, lights)) return 0;
        columns = Math.ceilDiv(width, TILE_SIZE);
        int rows = Math.ceilDiv(height, TILE_SIZE);
        tiles = Math.multiplyExact(columns, rows);
        int available = maxTexels - lights * LightBuffer.RECORD_TEXELS - tiles;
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
            float type = data.getFloat(settings);
            if ((type == LightSource.Type.VOLUMETRIC.ordinal() || type == LightSource.Type.SPOT.ordinal())
                    && data.getFloat(settings + 8) > 0) return true;
        }
        return false;
    }

    /**
     * Appends the tile headers and packed light indices after the light records.
     *
     * <p>Call only after {@link #prepare(ByteBuffer, int, Matrix4fc, int, int, int)} returns
     * a positive byte count. The buffer position must point to the beginning of the tile suffix.</p>
     *
     * @param data buffer containing the records and writable tile suffix
     * @param lights number of records used by the preceding {@code prepare} call
     */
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
        double x = data.getFloat(base);
        double y = data.getFloat(base + 4);
        double z = data.getFloat(base + 8);
        double radius = data.getFloat(base + 12);
        double radiusSquared = radius * radius;
        boolean panel = data.getFloat(base + 64) == LightSource.Type.AREA.ordinal();
        double w = m.m03() * x + m.m13() * y + m.m23() * z + m.m33();
        double dw = Math.sqrt(radiusSquared * lengthSquared(m.m03(), m.m13(), m.m23()));
        if (panel) dw += panelExtent(data, base, m.m03(), m.m13(), m.m23());
        if (!(w > dw)) {
            // Never divide across the eye plane, including panels tilted toward the camera.
            bounds[b] = bounds[b + 1] = 0;
            bounds[b + 2] = columns;
            bounds[b + 3] = tiles / columns;
            return;
        }
        double cx = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
        double cy = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
        double dxSquared = radiusSquared * lengthSquared(m.m00(), m.m10(), m.m20());
        double dySquared = radiusSquared * lengthSquared(m.m01(), m.m11(), m.m21());
        if (panel) {
            // Project both half axes onto each clip row. A wide panel need not be tall,
            // and the sum of absolute projections also covers reflection and shear.
            double dx = Math.sqrt(dxSquared) + panelExtent(data, base, m.m00(), m.m10(), m.m20());
            double dy = Math.sqrt(dySquared) + panelExtent(data, base, m.m01(), m.m11(), m.m21());
            panelBounds(b, width, cx, dx, w, dw);
            panelBounds(b + 1, height, cy, dy, w, dw);
            return;
        }
        double xw = (double) m.m00() * m.m03() + (double) m.m10() * m.m13() + (double) m.m20() * m.m23();
        double yw = (double) m.m01() * m.m03() + (double) m.m11() * m.m13() + (double) m.m21() * m.m23();
        double a = (w - dw) * (w + dw);
        sphereBounds(b, width, a, cx * w - radiusSquared * xw, cx * cx - dxSquared);
        sphereBounds(b + 1, height, a, cy * w - radiusSquared * yw, cy * cy - dySquared);
    }

    private void panelBounds(int slot, int pixels, double center, double extent, double w, double dw) {
        double low = center - extent;
        double high = center + extent;
        storeBounds(slot, pixels, low / (low < 0 ? w - dw : w + dw), high / (high > 0 ? w - dw : w + dw));
    }

    // At either screen extremum t, the plane X - tW is tangent to the sphere.
    // (cx - t*w)^2 = radius^2 * |rowX - t*rowW|^2 gives a*t^2 - 2*b*t + c = 0.
    private void sphereBounds(int slot, int pixels, double a, double b, double c) {
        double root = Math.sqrt(Math.max(0, b * b - a * c));
        storeBounds(slot, pixels, (b - root) / a, (b + root) / a);
    }

    private void storeBounds(int slot, int pixels, double low, double high) {
        int first = Math.clamp((int) ((low + 1) * .5 * pixels - 1), 0, pixels);
        int end = Math.clamp((int) ((high + 1) * .5 * pixels + 2), 0, pixels);
        bounds[slot] = first / TILE_SIZE;
        bounds[slot + 2] = Math.ceilDiv(end, TILE_SIZE);
    }

    private static double panelExtent(ByteBuffer data, int base, double x, double y, double z) {
        return axisExtent(data, base + 32, x, y, z) + axisExtent(data, base + 48, x, y, z);
    }

    private static double axisExtent(ByteBuffer data, int base, double x, double y, double z) {
        double projection = data.getFloat(base) * x + data.getFloat(base + 4) * y + data.getFloat(base + 8) * z;
        return Math.abs(projection) * data.getFloat(base + 12);
    }

    private static double lengthSquared(double x, double y, double z) {
        return x * x + y * y + z * z;
    }
}
