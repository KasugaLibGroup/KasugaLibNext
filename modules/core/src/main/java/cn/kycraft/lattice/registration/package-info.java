/**
 * Declarative registration tree, stage dispatch and generated Minecraft registrars.
 *
 * <p>Every registration is a node in a {@link cn.kycraft.lattice.registration.Reg} tree.
 * Modifiers and class-keyed properties inherit from parent nodes, and
 * {@link cn.kycraft.lattice.registration.Registry} attaches a tree to the common or client
 * dispatch pipeline without depending on mod initialization order.</p>
 */
package cn.kycraft.lattice.registration;
