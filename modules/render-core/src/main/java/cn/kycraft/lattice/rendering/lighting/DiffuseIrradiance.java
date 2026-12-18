package cn.kycraft.lattice.rendering.lighting;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Six nonnegative world-axis diffuse irradiance lobes in {@code +X,-X,+Y,-Y,+Z,-Z} order.
 *
 * <p>Squared direction cosines reconstruct a continuous irradiance field. Values and returned
 * vectors are copied so callers cannot mutate this instance.</p>
 */
public final class DiffuseIrradiance {
    /** Irradiance field with all six lobes set to zero. */
    public static final DiffuseIrradiance ZERO = new DiffuseIrradiance(new Vector3f(), new Vector3f(),
            new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f());
    private final float[] values = new float[18];

    /**
     * Creates an irradiance field from the six axis lobes.
     *
     * @param lobes values in {@code +X,-X,+Y,-Y,+Z,-Z} order
     * @throws IllegalArgumentException if the array does not contain six finite,
     *         nonnegative RGB vectors
     */
    public DiffuseIrradiance(Vector3fc... lobes) {
        if (lobes.length != 6) throw new IllegalArgumentException("Diffuse irradiance needs six lobes");
        for (int i = 0; i < 6; i++) {
            var v = lobes[i];
            if (v == null || !v.isFinite() || v.x() < 0 || v.y() < 0 || v.z() < 0)
                throw new IllegalArgumentException("Irradiance must be finite and nonnegative");
            values[i * 3] = v.x(); values[i * 3 + 1] = v.y(); values[i * 3 + 2] = v.z();
        }
    }
    /**
     * Returns a copy of one axis lobe.
     *
     * @param index lobe index from zero through five in {@code +X,-X,+Y,-Y,+Z,-Z} order
     * @return a new RGB vector for the selected lobe
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0,5]}
     */
    public Vector3f lobe(int index) { return new Vector3f(values[index * 3], values[index * 3 + 1], values[index * 3 + 2]); }

    /**
     * Samples the interpolated diffuse irradiance along a surface normal.
     *
     * @param normal finite, nonzero surface normal; it is normalized for sampling
     * @return sampled RGB irradiance
     * @throws IllegalArgumentException if the normal is non-finite or has zero length
     */
    public Vector3f sample(Vector3fc normal) {
        if (!normal.isFinite() || normal.lengthSquared() < 1e-12f) throw new IllegalArgumentException("Invalid irradiance normal");
        var n = new Vector3f(normal).normalize();
        return lobe(n.x < 0 ? 1 : 0).mul(n.x * n.x)
                .fma(n.y * n.y, lobe(n.y < 0 ? 3 : 2)).fma(n.z * n.z, lobe(n.z < 0 ? 5 : 4));
    }
    /**
     * Returns the arithmetic mean of the six axis lobes.
     *
     * @return average RGB irradiance
     */
    public Vector3f average() {
        var result = new Vector3f();
        for (int i = 0; i < 6; i++) result.add(lobe(i));
        return result.div(6);
    }
}
