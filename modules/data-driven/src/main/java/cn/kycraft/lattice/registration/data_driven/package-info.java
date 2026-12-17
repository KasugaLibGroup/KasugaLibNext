/**
 * Data-driven registration, validation, diagnostics and reload extension points.
 *
 * <p>Authors describe content in JSON and extend the framework with
 * {@link cn.kycraft.lattice.registration.data_driven.TypeHandler} for registration and
 * {@link cn.kycraft.lattice.registration.data_driven.reload.ReloadHandler} for resource
 * reloads. The pipeline deduplicates ids before applying handlers and reports every failure
 * through {@link cn.kycraft.lattice.registration.data_driven.diagnostics.Diagnostics}.</p>
 */
package cn.kycraft.lattice.registration.data_driven;
