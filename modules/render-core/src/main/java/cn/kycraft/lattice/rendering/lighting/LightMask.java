package cn.kycraft.lattice.rendering.lighting;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.DoubleBinaryOperator;

/**
 * Immutable scalar samples in a light's local frame. Create once and share across lights and frames.
 * Both the illuminated surface and the scattering medium use the interpolated mask.
 */
public final class LightMask {
    /** A local density function evaluated once per grid vertex. */
    @FunctionalInterface
    public interface Field {
        /** @return relative density in [0, 1] at local coordinates in [-1, 1] */
        double sample(double x, double y, double z);
    }

    private final int size;
    private final boolean projected;
    private final float[] samples;
    /** Normalized {minX, minY, minZ, maxX, maxY, maxZ} of non-zero voxels; null when projected. */
    private final float[] bounds;

    /**
     * Samples a pattern projected down a spot. The outer cone maps to the unit disk,
     * but the callback runs on the full square grid, including its corners.
     *
     * @param size samples per side, 2 through 256
     * @param pattern transmission in [0, 1] at local (u, v) in [-1, 1]²
     * @return a bilinearly filtered spot mask
     * @throws IllegalArgumentException if the size is outside the allowed range or a sample is not finite and in [0, 1]
     */
    public static LightMask projected(int size, DoubleBinaryOperator pattern) {
        Objects.requireNonNull(pattern, "pattern");
        return new LightMask(size, true, (x, y, z) -> pattern.applyAsDouble(x, y));
    }

    /**
     * Samples a density field on a Cartesian grid in the cube from -1 to 1 on each axis.
     * The callback runs even at grid coordinates outside the influence sphere; the renderer
     * evaluates the result only within the light's influence.
     *
     * @param size samples per axis, 2 through 64
     * @param field local coordinates are in units of the light's range
     * @return a trilinearly filtered volume mask
     * @throws IllegalArgumentException if the size is outside the allowed range or a sample is not finite and in [0, 1]
     */
    public static LightMask volume(int size, Field field) {
        return new LightMask(size, false, Objects.requireNonNull(field, "field"));
    }

    private LightMask(int size, boolean projected, Field field) {
        int limit = projected ? 256 : 64;
        if (size < 2 || size > limit) throw new IllegalArgumentException("Expected mask size in [2, " + limit + "]");
        this.size = size;
        this.projected = projected;
        int layers = projected ? 1 : size;
        samples = new float[(size * size * layers + 3) & ~3];
        int index = 0;
        for (int z = 0; z < layers; z++) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    double value = field.sample(coordinate(x), coordinate(y), projected ? 0 : coordinate(z));
                    if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Expected a mask value in [0, 1]");
                    samples[index++] = (float) value;
                }
            }
        }
        bounds = projected ? null : support();
    }

    /** Tight axis-aligned bounds of the trilinear interpolant's support, or the full grid when empty. */
    private float[] support() {
        int firstX = size, lastX = -1, firstY = size, lastY = -1, firstZ = size, lastZ = -1;
        for (int z = 0; z < size; z++) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (samples[(z * size + y) * size + x] > 0) {
                        firstX = Math.min(firstX, x);
                        lastX = Math.max(lastX, x);
                        firstY = Math.min(firstY, y);
                        lastY = Math.max(lastY, y);
                        firstZ = Math.min(firstZ, z);
                        lastZ = Math.max(lastZ, z);
                    }
                }
            }
        }
        if (lastX < 0) return new float[] {-1, -1, -1, 1, 1, 1};
        return new float[] {(float) coordinate(Math.max(0, firstX - 1)), (float) coordinate(Math.max(0, firstY - 1)),
                (float) coordinate(Math.max(0, firstZ - 1)), (float) coordinate(Math.min(size - 1, lastX + 1)),
                (float) coordinate(Math.min(size - 1, lastY + 1)), (float) coordinate(Math.min(size - 1, lastZ + 1))};
    }

    private double coordinate(int index) { return 2.0 * index / (size - 1) - 1; }

    /** @return whether this mask projects onto a spot cone */
    public boolean projected() { return projected; }

    /** @return normalized non-zero voxel bounds, or {@code null} for projected masks */
    float[] bounds() { return bounds; }

    /** @return number of RGBA32F texels including the two-texel grid header and padding */
    public int texels() { return 2 + samples.length / 4; }

    /**
     * Appends the two-texel header followed by four scalar samples per texel, X varying fastest.
     * Header texel 0 is (size, mask kind, boundsMin.xy), texel 1 is (boundsMin.z, boundsMax.xyz);
     * mask kind is 1 for projected 2D grids and 0 for 3D volumes, which store the normalized
     * bounds of their non-zero samples so shaders can clip marching rays against the active region.
     */
    public void write(ByteBuffer output) {
        if (projected) {
            output.putFloat(size).putFloat(1).putFloat(0).putFloat(0);
            output.putFloat(0).putFloat(0).putFloat(0).putFloat(0);
        } else {
            output.putFloat(size).putFloat(0).putFloat(bounds[0]).putFloat(bounds[1]);
            output.putFloat(bounds[2]).putFloat(bounds[3]).putFloat(bounds[4]).putFloat(bounds[5]);
        }
        output.asFloatBuffer().put(samples);
        output.position(output.position() + samples.length * Float.BYTES);
    }
}
