/**
 * Public Minecraft-facing model handles and rendering entry points.
 *
 * <p>{@link cn.kycraft.lattice.rendering.models.mc.api.McModelHandle} is the render-side gateway
 * for mounting an existing UML model instance, placing it in the world, selecting a render
 * schedule and attaching anchor callbacks. It works together with the logic-side state machine
 * without taking ownership of animation inputs.</p>
 */
package cn.kycraft.lattice.rendering.models.mc.api;
