/**
 * Optional Micronaut dependency injection and side-aware environment wiring.
 *
 * <p>{@link cn.kycraft.lattice.inject.ModApplicationContext} creates and starts contexts for
 * mods that need beans, configuration or saved-data injection. Side restrictions such as
 * {@link cn.kycraft.lattice.inject.class_loader.BeanOnlyIn.Client} keep client-only classes
 * off dedicated servers.</p>
 */
package cn.kycraft.lattice.inject;
