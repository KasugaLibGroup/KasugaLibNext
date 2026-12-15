package cn.kycraft.lattice.scripting.discovery;

import jakarta.annotation.Nullable;

import java.util.List;

public record PackageInfo(
        @Nullable String name,
        @Nullable String engine,
        @Nullable String description,
        @Nullable String version,
        @Nullable String main,
        List<String> workspaces,
        EntryConfig entry
) {
    public record EntryConfig(
            List<String> server,
            List<String> client,
            List<String> common,
            List<String> register
    ) {
        public EntryConfig(List<String> server, List<String> client, List<String> common) {
            this(server, client, common, List.of());
        }
    }
}
