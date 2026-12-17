package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.discovery.PackageInfo;

/**
 * A discovered script package bound to its resources and selected engine.
 *
 * @param info metadata loaded from the package manifest
 * @param packResources resource view that owns the package files
 * @param packRelativeRoot package root path within the resource view
 * @param engine resolved script engine used to load the package's scripts
 */
public record ResolvedPackage(
    PackageInfo info,
    ScopedPackResources packResources,
    String packRelativeRoot,
    ScriptEngineType<?> engine
) {}
