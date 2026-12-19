package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3f;

import java.util.Objects;

/**
 * Hit result of a ray query against dynamic rigid bodies.
 * @param body hit body
 * @param point hit point in origin-relative simulation coordinates, copied on construction and read
 * @param distance nonnegative distance along the ray in simulation units
 */
public record RayHit(SimBody body, Vector3f point, float distance) {
    /**
     * Snapshots the supplied hit point.
     * @throws IllegalArgumentException if the point or distance is non-finite, or the distance is negative
     * @throws NullPointerException if the body or point is null
     */
    public RayHit {
        Objects.requireNonNull(body, "body");
        point = new Vector3f(Objects.requireNonNull(point, "point"));
        if (!point.isFinite() || !Float.isFinite(distance) || distance < 0f) {
            throw new IllegalArgumentException("ray hit must be finite and in front of the origin");
        }
    }

    /**
     * Returns a copy of the hit point; changing it does not change the result.
     * @return mutable copy in simulation coordinates
     */
    @Override public Vector3f point() { return new Vector3f(point); }
}
