package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable output of discovery, parsing, selection, validation, and registry-claim checks.
 */
public record PreparedContent(
        String hostModId,
        BuildOptions options,
        List<SourceDescriptor> sources,
        List<LocatedDefinition<?>> definitions,
        List<LocatedDefinition<?>> allDefinitions,
        List<LocatedContentPath> registerFiles,
        List<LocatedContentPath> reloadFiles,
        List<LocatedIndexPath> indexFiles,
        List<RegistryClaim> claims,
        List<BuildDiagnostic> diagnostics,
        Map<String, Set<String>> dependencies,
        Set<String> reservedSymbols,
        PreparedArtifacts artifacts
) {
    public PreparedContent(
            String hostModId,
            BuildOptions options,
            List<SourceDescriptor> sources,
            List<LocatedDefinition<?>> definitions,
            List<LocatedDefinition<?>> allDefinitions,
            List<LocatedContentPath> registerFiles,
            List<LocatedContentPath> reloadFiles,
            List<RegistryClaim> claims,
            List<BuildDiagnostic> diagnostics,
            Map<String, Set<String>> dependencies,
            Set<String> reservedSymbols
    ) {
        this(
                hostModId,
                options,
                sources,
                definitions,
                allDefinitions,
                registerFiles,
                reloadFiles,
                List.of(),
                claims,
                diagnostics,
                dependencies,
                reservedSymbols,
                PreparedArtifacts.empty()
        );
    }

    public PreparedContent(
            String hostModId,
            BuildOptions options,
            List<SourceDescriptor> sources,
            List<LocatedDefinition<?>> definitions,
            List<LocatedDefinition<?>> allDefinitions,
            List<LocatedContentPath> registerFiles,
            List<LocatedContentPath> reloadFiles,
            List<LocatedIndexPath> indexFiles,
            List<RegistryClaim> claims,
            List<BuildDiagnostic> diagnostics,
            Map<String, Set<String>> dependencies,
            Set<String> reservedSymbols
    ) {
        this(
                hostModId,
                options,
                sources,
                definitions,
                allDefinitions,
                registerFiles,
                reloadFiles,
                indexFiles,
                claims,
                diagnostics,
                dependencies,
                reservedSymbols,
                PreparedArtifacts.empty()
        );
    }

    public PreparedContent {
        Objects.requireNonNull(hostModId, "hostModId");
        Objects.requireNonNull(options, "options");
        sources = List.copyOf(sources);
        definitions = List.copyOf(definitions);
        allDefinitions = List.copyOf(allDefinitions);
        registerFiles = List.copyOf(registerFiles);
        reloadFiles = List.copyOf(reloadFiles);
        indexFiles = List.copyOf(indexFiles);
        claims = List.copyOf(claims);
        diagnostics = List.copyOf(diagnostics);
        dependencies = immutableCopy(dependencies);
        reservedSymbols = Set.copyOf(reservedSymbols);
        Objects.requireNonNull(artifacts, "artifacts");
    }

    public boolean hasBlockingDiagnostics() {
        return diagnostics.stream().anyMatch(BuildDiagnostic::blocking);
    }

    private static Map<String, Set<String>> immutableCopy(Map<String, Set<String>> input) {
        Map<String, Set<String>> copy = new LinkedHashMap<>();
        input.forEach((key, value) -> copy.put(key, Set.copyOf(value)));
        return Map.copyOf(copy);
    }
}
