/**
 * Core entry points for Lattice.
 *
 * <p>{@link cn.kycraft.lattice.Lattice} owns the shared Micronaut context and startup event.
 * Downstream mods usually create their registration root with
 * {@link cn.kycraft.lattice.LatticeRegistry#getRegistryOf(String)} and attach their content
 * under that root.</p>
 */
package cn.kycraft.lattice;
