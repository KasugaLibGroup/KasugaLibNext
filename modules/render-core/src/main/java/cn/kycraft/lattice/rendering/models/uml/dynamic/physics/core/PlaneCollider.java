package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3f;

/** Handle for a static plane registered in a rigid-body world. */
public final class PlaneCollider {
    private final Vector3f normal;
    private final float offset;
    private final float friction;
    private final float restitution;

    PlaneCollider(Vector3f normal, float offset, float friction, float restitution) {
        this.normal = new Vector3f(normal);
        this.offset = offset;
        this.friction = friction;
        this.restitution = restitution;
    }

    /**
     * Returns the registered unit normal of the plane.
     * @return mutable copy in simulation axes
     */
    public Vector3f normal() { return new Vector3f(normal); }
    /**
     * Returns the distance used in the plane equation {@code normal dot position = offset}.
     * @return signed offset from the simulation origin along the unit normal
     */
    public float offset() { return offset; }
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
    Vector3f normalRef() { return normal; }
}
