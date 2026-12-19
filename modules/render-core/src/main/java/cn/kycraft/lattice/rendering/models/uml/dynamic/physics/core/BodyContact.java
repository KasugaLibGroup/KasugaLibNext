package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3f;

import java.util.Objects;
import java.util.Optional;

/**
 * One Box3D contact point queried from the perspective of {@link #body()}.
 * @param body body whose contacts were queried
 * @param other other tracked body, or empty for a collider without a tracked body
 * @param point contact point in origin-relative simulation coordinates, copied on construction and read
 * @param normal normal pointing from the other shape toward the queried body, copied on construction and read
 * @param separation signed contact separation; nonpositive values denote touching or penetration
 * @param normalImpulse normal impulse reported for the contact point
 * @param totalNormalImpulse total normal impulse reported by the solver for the contact point
 * @param normalVelocity signed relative normal velocity reported by the solver
 */
public record BodyContact(SimBody body, Optional<SimBody> other,
                          Vector3f point, Vector3f normal,
                          float separation, float normalImpulse,
                          float totalNormalImpulse, float normalVelocity) {
    /**
     * Snapshots the contact position and normal. Does not normalize the supplied vector.
     * @throws IllegalArgumentException if any vector or scalar is non-finite
     * @throws NullPointerException if the body, optional peer, point or normal is null
     */
    public BodyContact {
        Objects.requireNonNull(body, "body");
        other = Objects.requireNonNull(other, "other");
        point = new Vector3f(Objects.requireNonNull(point, "point"));
        normal = new Vector3f(Objects.requireNonNull(normal, "normal"));
        if (!point.isFinite() || !normal.isFinite()
                || !Float.isFinite(separation) || !Float.isFinite(normalImpulse)
                || !Float.isFinite(totalNormalImpulse) || !Float.isFinite(normalVelocity)) {
            throw new IllegalArgumentException("contact values must be finite");
        }
    }

    /**
     * Returns a copy of the contact point.
     * @return mutable copy in simulation coordinates
     */
    @Override public Vector3f point() { return new Vector3f(point); }
    /**
     * Returns a copy of the normal from the other shape toward the queried body.
     * @return mutable normal copy
     */
    @Override public Vector3f normal() { return new Vector3f(normal); }
    /**
     * Classifies points with nonpositive separation or a positive accumulated normal impulse as touching.
     * @return true if either test passes
     */
    public boolean touching() { return separation <= 0f || totalNormalImpulse > 0f; }
}
