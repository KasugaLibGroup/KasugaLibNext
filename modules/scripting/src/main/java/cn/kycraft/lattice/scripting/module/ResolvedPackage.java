package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.discovery.PackageInfo;

public record ResolvedPackage(
    PackageInfo info,
    ScopedPackResources packResources,
    String packRelativeRoot,
    ScriptEngineType<?> engine
) {}
