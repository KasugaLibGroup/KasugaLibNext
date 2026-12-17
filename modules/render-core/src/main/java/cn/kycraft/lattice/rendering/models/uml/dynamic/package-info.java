/**
 * Runtime animation, posing, IK, physics and proxy state for immutable UML models.
 *
 * <p>{@link cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance} owns per-instance
 * skeleton, material and morph state. Logical ticks advance state machines and physics;
 * render sampling interpolates without advancing time. Proxy sessions bind external game
 * elements to the same managed scope and target abstractions.</p>
 */
package cn.kycraft.lattice.rendering.models.uml.dynamic;
