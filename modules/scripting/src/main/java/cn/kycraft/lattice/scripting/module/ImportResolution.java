package cn.kycraft.lattice.scripting.module;

import java.util.List;

/**
 * Parsed target of a package-aware module import.
 *
 * @param packageName registered package name selected by the import
 * @param relativePath normalized path segments inside that package
 */
public record ImportResolution(
    String packageName,
    List<String> relativePath
) {}
