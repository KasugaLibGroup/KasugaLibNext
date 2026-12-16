package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.Objects;
import org.joml.Vector3f;

/** Local Euler bounds relative to the animated/bind pose; radians, XYZ order. */
public record IkLegacyRotationLimit(Vector3f minimum, Vector3f maximum) {
    public IkLegacyRotationLimit {
        minimum = vector(minimum); maximum = vector(maximum);
        if (minimum.x > maximum.x || minimum.y > maximum.y || minimum.z > maximum.z) {
            throw new IllegalArgumentException("rotation minimum exceeds maximum");
        }
    }
    @Override public Vector3f minimum() { return new Vector3f(minimum); }
    @Override public Vector3f maximum() { return new Vector3f(maximum); }

    private static Vector3f vector(Vector3f value) {
        Vector3f copy = new Vector3f(Objects.requireNonNull(value, "vector"));
        if (!copy.isFinite()) throw new IllegalArgumentException("non-finite vector");
        return copy;
    }
}
