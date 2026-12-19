package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3dc;

/**
 * Supplies static collision geometry to a simulation world. Implementations translate
 * host-world geometry (for example Minecraft blocks) into planes, boxes and
 * environment-mesh cells.
 */
@FunctionalInterface
public interface CollisionEnvironment {
    /**
     * Refreshes colliders before a simulation update that has at least one fixed
     * step to run. The world calls this once for the update, not once per fixed step.
     *
     * @param world world whose static colliders are refreshed
     */
    void update(RigidBodyWorld world);

    /**
     * Refreshes colliders for the swept world-space region before character movement.
     * The default implementation ignores the bounds and calls {@link #update(RigidBodyWorld)}.
     *
     * @param world world whose static colliders are refreshed
     * @param minimum lower corner of the swept region in host-world coordinates
     * @param maximum upper corner of the swept region in host-world coordinates
     */
    default void updateQuery(RigidBodyWorld world, Vector3dc minimum, Vector3dc maximum) { update(world); }
}
