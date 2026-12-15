package cn.kycraft.lattice.slp.graalpy.module;

import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.module.ModuleId;
import cn.kycraft.lattice.scripting.module.ModuleResolver;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves an in-package script path to a concrete {@code .py} file inside the package's own
 * resource root.
 *
 * <p>An extensionless path prefers a Python package over a same-named file. An explicit
 * {@code .py} suffix selects the file directly.
 *
 * <p>Every entry point funnels through {@link #locateScript}: relative {@code require} calls, the
 * package {@code main} entry and the {@code package.toml} {@code entry.*} names. Entry names arrive
 * as a <em>single</em> segment that may itself contain slashes, so each segment is split on {@code /}
 * again before the {@code ..} check — otherwise an entry named {@code a/../../b} would slip past.
 */
public class PyModuleResolver implements ModuleResolver {

    @Override
    @Nullable
    public ResolvedScript locateScript(ResolvedPackage pkg, List<String> relativeSegments) {
        List<String> segments = relativeSegments.isEmpty() ? mainSegments(pkg) : relativeSegments;

        if (segments.isEmpty()) return null;

        List<String> normalized = normalizeSegments(segments);
        if (normalized == null) {
            return null; // the path climbs above the package root
        }
        if (normalized.isEmpty()) {
            // Degenerate path that normalises back onto the package root (`./`, `sub/..`): keep the
            // "resolve the declared main entry" semantics.
            normalized = normalizeSegments(mainSegments(pkg));
            if (normalized == null || normalized.isEmpty()) return null;
        }

        String basePath = String.join("/", normalized);

        List<String> candidates = basePath.endsWith(".py")
                ? List.of(basePath) : List.of(basePath + "/__init__.py", basePath + ".py");

        for (String candidate : candidates) {
            if (pkg.packResources().isRegularFile(pkg.packRelativeRoot(), candidate)) {
                return new ResolvedScript(candidate, pkg.packResources(), new ModuleId(normalized), pkg);
            }
        }

        return null;
    }

    private static List<String> mainSegments(ResolvedPackage pkg) {
        return pkg.info().main() != null ? List.of(pkg.info().main()) : List.of();
    }

    /**
     * Splits, drops and resolves {@code relativeSegments} into a normalised segment list, or returns
     * {@code null} when a {@code ..} would pop past the package root. Empty segments (including the
     * leftover of a leading {@code /}) and {@code .} segments are dropped, matching
     * {@code ScopedPackResources.safeResolve}'s slash stripping.
     */
    @Nullable
    private static List<String> normalizeSegments(List<String> relativeSegments) {
        List<String> normalized = new ArrayList<>();
        for (String raw : relativeSegments) {
            for (String part : raw.split("/")) {
                if (part.isEmpty() || part.equals(".")) {
                    continue;
                }
                if (part.equals("..")) {
                    if (normalized.isEmpty()) {
                        return null; // would escape the package root
                    }
                    normalized.remove(normalized.size() - 1);
                } else {
                    normalized.add(part);
                }
            }
        }
        return normalized;
    }

    @Override
    public String getExtension() {
        return "py";
    }
}
