package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable solid box used by an incrementally updated environment cell.
 * @param minimum lower corner in environment-mesh coordinates
 * @param maximum upper corner in environment-mesh coordinates
 */
public record EnvironmentBox(Vector3f minimum, Vector3f maximum) {
    /**
     * Copies both corners and requires a finite, positive extent on every axis.
     * @throws IllegalArgumentException if any extent is nonpositive or a bound is non-finite
     * @throws NullPointerException if either corner is null
     */
    public EnvironmentBox {
        minimum = new Vector3f(Objects.requireNonNull(minimum, "minimum"));
        maximum = new Vector3f(Objects.requireNonNull(maximum, "maximum"));
        if (!minimum.isFinite() || !maximum.isFinite()
                || minimum.x >= maximum.x || minimum.y >= maximum.y || minimum.z >= maximum.z) {
            throw new IllegalArgumentException("environment box bounds must be finite and non-empty");
        }
    }

    /**
     * Returns a copy of the lower corner.
     * @return mutable copy in environment-mesh coordinates
     */
    @Override public Vector3f minimum() { return new Vector3f(minimum); }
    /**
     * Returns a copy of the upper corner.
     * @return mutable copy in environment-mesh coordinates
     */
    @Override public Vector3f maximum() { return new Vector3f(maximum); }
}
