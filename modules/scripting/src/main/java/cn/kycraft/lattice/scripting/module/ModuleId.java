package cn.kycraft.lattice.scripting.module;

import java.util.List;

/**
 * A script module path represented as ordered path segments.
 *
 * @param segments ordered path segments relative to the owning package; an empty list identifies its root
 */
public record ModuleId(List<String> segments) {

    /**
     * Joins the module segments using forward slashes.
     *
     * @return package-relative module path, or the empty string for the package root
     */
    public String toPath() {
        return String.join("/", segments);
    }

    /**
     * Checks whether this identifier points to the package root.
     *
     * @return true when no path segments are present
     */
    public boolean isPackageRoot() {
        return segments.isEmpty();
    }
}
