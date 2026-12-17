/**
 * Engine-independent scripting runtime, package discovery and host bindings.
 *
 * <p>{@link cn.kycraft.lattice.scripting.ScriptRuntime} owns script threads per resource
 * manager and serializes package reloads. Engine implementations conform to
 * {@link cn.kycraft.lattice.scripting.ScriptEngine}; packages declare their entry points and
 * dependencies in {@code package.toml} and run on dedicated script threads.</p>
 */
package cn.kycraft.lattice.scripting;
