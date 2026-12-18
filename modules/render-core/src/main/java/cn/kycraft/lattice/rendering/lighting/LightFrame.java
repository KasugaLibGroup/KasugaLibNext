package cn.kycraft.lattice.rendering.lighting;

import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * Immutable placement of a local light.
 *
 * <p>The transform maps the light's local coordinates into world space. It is copied on
 * construction and when read; rectangle axes retain parent rotation, roll and scale.</p>
 *
 * @param source light settings in local coordinates
 * @param transform finite, affine, invertible local-to-world transform
 */
public record LightFrame(LightSource source, Matrix4d transform) {
    /**
     * Creates a frame from a read-only matrix.
     *
     * @param source light settings in local coordinates
     * @param transform finite, affine, invertible local-to-world transform
     * @throws IllegalArgumentException if the transform is non-finite, non-affine or singular
     */
    public LightFrame(LightSource source, Matrix4dc transform) { this(source, new Matrix4d(transform)); }

    /**
     * Validates and copies the frame values.
     *
     * @throws NullPointerException if {@code source} or {@code transform} is {@code null}
     * @throws IllegalArgumentException if the transform is non-finite, non-affine or singular
     */
    public LightFrame {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(transform, "transform");
        if (!transform.isFinite() || !transform.isAffine() || transform.determinant() == 0) {
            throw new IllegalArgumentException("Light transform must be finite, affine and invertible");
        }
        transform = new Matrix4d(transform);
    }

    /**
     * Places a source directly in world coordinates using the identity transform.
     *
     * @param source light settings
     * @return a frame with no parent-space transform
     */
    public static LightFrame world(LightSource source) { return new LightFrame(source, new Matrix4d()); }

    /**
     * Returns a copy of the local-to-world transform.
     *
     * @return a mutable copy of the stored matrix
     */
    @Override public Matrix4d transform() { return new Matrix4d(transform); }

    /**
     * Returns the transformed world-space position of the source.
     *
     * @return a new vector containing the world-space position
     */
    public Vector3d position() { return transform.transformPosition(new Vector3d(source.x(), source.y(), source.z())); }

    /**
     * Returns the conservative scale factor used to enclose range and volume under the transform.
     *
     * <p>Orthogonal axes use the largest axis scale. Shear uses a matrix norm bound.</p>
     *
     * @return a positive scale factor
     */
    public double rangeScale() {
        double one = Math.max(Math.abs(transform.m00()) + Math.abs(transform.m01()) + Math.abs(transform.m02()),
                Math.max(Math.abs(transform.m10()) + Math.abs(transform.m11()) + Math.abs(transform.m12()),
                        Math.abs(transform.m20()) + Math.abs(transform.m21()) + Math.abs(transform.m22())));
        double infinity = Math.max(Math.abs(transform.m00()) + Math.abs(transform.m10()) + Math.abs(transform.m20()),
                Math.max(Math.abs(transform.m01()) + Math.abs(transform.m11()) + Math.abs(transform.m21()),
                        Math.abs(transform.m02()) + Math.abs(transform.m12()) + Math.abs(transform.m22())));
        // For orthogonal columns this is the largest axis scale; avoid enlarging rotated rigid lights.
        Vector3d x = transform.transformDirection(new Vector3d(1, 0, 0));
        Vector3d y = transform.transformDirection(new Vector3d(0, 1, 0));
        Vector3d z = transform.transformDirection(new Vector3d(0, 0, 1));
        double maximum = Math.max(x.length(), Math.max(y.length(), z.length()));
        double tolerance = maximum * maximum * 1e-6;
        if (Math.abs(x.dot(y)) <= tolerance && Math.abs(x.dot(z)) <= tolerance && Math.abs(y.dot(z)) <= tolerance) return maximum;
        return Math.sqrt(one * infinity);
    }
}
