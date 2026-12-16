package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Vector3dc;

/**
 * Refreshes static colliders once per world step. Implementations translate
 * host-world geometry (for example Minecraft blocks) into planes, boxes and
 * environment-mesh cells.
 */
@FunctionalInterface
public interface CollisionEnvironment {
    void update(RigidBodyWorld world);

    /** Refreshes geometry in a swept world-space region before a spatial query. */
    default void updateQuery(RigidBodyWorld world, Vector3dc minimum, Vector3dc maximum) { update(world); }
}
