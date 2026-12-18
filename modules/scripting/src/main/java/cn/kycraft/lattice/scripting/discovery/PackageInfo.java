package cn.kycraft.lattice.scripting.discovery;

import jakarta.annotation.Nullable;

import java.util.List;

/**
 * Metadata read from a script package's {@code package.toml} file.
 *
 * @param name package name used for package-to-package resolution; may be absent for legacy packages
 * @param engine identifier of the script engine that owns this package
 * @param description human-readable package description
 * @param version package version declared by the author
 * @param main package's declared main script path
 * @param workspaces glob patterns used to discover child packages under the scripts root
 * @param entry script paths grouped by the runtime phase or logical side that executes them
 */
public record PackageInfo(
        @Nullable String name,
        @Nullable String engine,
        @Nullable String description,
        @Nullable String version,
        @Nullable String main,
        List<String> workspaces,
        EntryConfig entry
) {
    /**
     * Entry scripts selected for common, side-specific, and registration execution.
     *
     * @param server scripts executed on the server logical side
     * @param client scripts executed on the client logical side
     * @param common scripts executed on both sides before side-specific entries
     * @param register scripts executed during data-driven content registration
     */
    public record EntryConfig(
            List<String> server,
            List<String> client,
            List<String> common,
            List<String> register
    ) {
        /**
         * Creates an entry configuration without registration scripts.
         *
         * @param server server-side entry script paths
         * @param client client-side entry script paths
         * @param common entry script paths shared by both sides
         */
        public EntryConfig(List<String> server, List<String> client, List<String> common) {
            this(server, client, common, List.of());
        }
    }
}
