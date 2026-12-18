package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptException;

/**
 * Resolves a module name as seen from a specific source file into a loaded module handle.
 *
 * <p>Language-neutral: an engine supplies one implementation and injects it as its own
 * {@code require} (or equivalent) callable. The two arguments are the module name exactly as the
 * script wrote it and the source path of the file that asked, which is what makes in-package
 * relative resolution owner-scoped.
 *
 * <p>Returning {@code null} means "not found" — the engine turns that into its language's
 * module-not-found error.
 */
@FunctionalInterface
public interface RequireResolver {
    ScriptModuleHandle resolve(String moduleName, String fromSourcePath) throws ScriptException;

    default ScriptModuleHandle resolve(String moduleName, String fromSourcePath, ResolvedPackage owner)
            throws ScriptException {
        return resolve(moduleName, fromSourcePath);
    }
}
