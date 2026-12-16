package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.Objects;
import org.joml.Vector3f;

/** Axis and reference direction are in the driver's uncorrected local frame; radians. */
public record IkLegacyHinge(Vector3f axis, Vector3f reference, float minimum, float maximum)
        implements IkLegacyJoint {
    public IkLegacyHinge {
        axis = vector(axis); reference = vector(reference);
        if (axis.lengthSquared() < 1e-12f || reference.lengthSquared() < 1e-12f
                || !Float.isFinite(minimum) || !Float.isFinite(maximum)
                || minimum < -(float) Math.PI || maximum > (float) Math.PI || minimum > maximum) {
            throw new IllegalArgumentException("invalid hinge axes or angles");
        }
        axis.normalize(); reference.normalize();
        if (Math.abs(axis.dot(reference)) > 1e-4f) {
            throw new IllegalArgumentException("hinge axis and reference must be perpendicular");
        }
    }
    @Override public Vector3f axis() { return new Vector3f(axis); }
    @Override public Vector3f reference() { return new Vector3f(reference); }

    private static Vector3f vector(Vector3f value) {
        Vector3f copy = new Vector3f(Objects.requireNonNull(value, "vector"));
        if (!copy.isFinite()) throw new IllegalArgumentException("non-finite vector");
        return copy;
    }
}
