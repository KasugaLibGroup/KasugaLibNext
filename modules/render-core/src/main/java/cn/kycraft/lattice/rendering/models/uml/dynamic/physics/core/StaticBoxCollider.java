package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3f;

/** Handle for a static axis-aligned box registered in a rigid-body world. */
public final class StaticBoxCollider {
    private final Vector3f minimum;
    private final Vector3f maximum;
    private final float friction;
    private final float restitution;

    StaticBoxCollider(Vector3f minimum, Vector3f maximum, float friction, float restitution) {
        this.minimum = new Vector3f(minimum);
        this.maximum = new Vector3f(maximum);
        this.friction = friction;
        this.restitution = restitution;
    }

    /**
     * Returns a copy of the lower corner.
     * @return mutable copy in origin-relative simulation coordinates
     */
    public Vector3f minimum() { return new Vector3f(minimum); }
    /**
     * Returns a copy of the upper corner.
     * @return mutable copy in origin-relative simulation coordinates
     */
    public Vector3f maximum() { return new Vector3f(maximum); }
    /**
     * Returns the registered friction coefficient.
     * @return stored material coefficient
     */
    public float friction() { return friction; }
    /**
     * Returns the registered restitution coefficient.
     * @return stored material coefficient
     */
    public float restitution() { return restitution; }
    Vector3f minimumRef() { return minimum; }
    Vector3f maximumRef() { return maximum; }
}
