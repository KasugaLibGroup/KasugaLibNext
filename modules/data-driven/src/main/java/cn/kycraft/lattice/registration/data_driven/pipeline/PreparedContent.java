package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Output of discovery, parsing, selection, validation, and registry-claim checks.
 *
 * <p>The session collections and dependency sets are copied, but their entries
 * and the parsed definition values are not deep-copied. Preparation may report
 * blocking diagnostics; having a prepared result does not imply it can be applied.
 *
 * @param hostModId mod that owns the registration session
 * @param options strict or legacy build policy
 * @param sources descriptors of the prepared sources
 * @param definitions definitions selected for apply, before apply ordering
 * @param allDefinitions parsed candidates, including definitions not selected
 * @param registerFiles discovered registration files with their source provenance
 * @param reloadFiles discovered reload files with their source provenance
 * @param indexFiles discovered content index files with their source provenance
 * @param claims final registry entries claimed by selected definitions
 * @param diagnostics collected preparation diagnostics
 * @param dependencies owner IDs mapped to their declared dependencies
 * @param reservedSymbols symbol names reserved by the host
 * @param artifacts prepared objects available to the apply phase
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
    /**
     * Creates prepared content without index-file provenance or compiled artifacts.
     */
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

    /**
     * Creates prepared content with index-file provenance but no compiled artifacts.
     */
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

    /**
     * Copies the collection containers and checks required values.
     *
     * @throws NullPointerException if a component is null or a copied collection contains null
     */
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

    /**
     * Checks the diagnostic severities without applying the build policy.
     *
     * @return whether any preparation diagnostic is blocking
     */
    public boolean hasBlockingDiagnostics() {
        return diagnostics.stream().anyMatch(BuildDiagnostic::blocking);
    }

    private static Map<String, Set<String>> immutableCopy(Map<String, Set<String>> input) {
        Map<String, Set<String>> copy = new LinkedHashMap<>();
        input.forEach((key, value) -> copy.put(key, Set.copyOf(value)));
        return Map.copyOf(copy);
    }
}
