package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;

import java.io.IOException;
import java.io.InputStream;

/**
 * A script file located within a resolved package.
 *
 * @param filePath file path relative to the owning package root
 * @param pack resource view from which the file is opened
 * @param moduleId normalized identifier used for module lookup and caching
 * @param owner resolved package that determines the file's engine and root
 */
public record ResolvedScript(
    String filePath,
    ScopedPackResources pack,
    ModuleId moduleId,
    ResolvedPackage owner
) {
    /**
     * Opens this script from its package resource root.
     *
     * @return input stream for the script contents; the caller must close it
     * @throws IOException if the resource cannot be opened
     */
    public InputStream open() throws IOException {
        return pack.open(owner.packRelativeRoot(), filePath);
    }
}
