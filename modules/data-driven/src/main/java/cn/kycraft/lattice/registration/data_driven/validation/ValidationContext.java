package cn.kycraft.lattice.registration.data_driven.validation;

import cn.kycraft.lattice.registration.data_driven.pipeline.BuildDiagnostic.Code;
import cn.kycraft.lattice.registration.data_driven.pipeline.DefinitionKey;
import cn.kycraft.lattice.registration.data_driven.pipeline.JsonPointers;
import cn.kycraft.lattice.registration.data_driven.pipeline.LocatedDefinition;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only access to the prepared session for side-effect-free handler validation.
 */
public interface ValidationContext {
    /**
     * Returns the mod ID that owns the registration session.
     *
     * @return the host mod ID, not necessarily the owner of the current source
     */
    String hostModId();

    /**
     * Returns the current definition's source metadata.
     *
     * @return the source descriptor
     */
    SourceDescriptor source();

    /**
     * Returns the current source's session priority.
     *
     * @return source order; higher priorities win when source selection allows overrides
     */
    int sourceOrder();

    /**
     * Returns the parsed definition being checked.
     *
     * @return the definition and its source provenance
     */
    LocatedDefinition<?> currentDefinition();

    /**
     * Reports the current source owner's declared dependencies, without expanding transitive dependencies.
     *
     * @return direct dependency owner IDs
     */
    Set<String> directDependencies();

    /**
     * Looks up a unique visible candidate; does not pick a winner among ambiguous candidates.
     *
     * @param key definition identity
     * @return the sole visible candidate, or empty for zero or multiple candidates
     */
    Optional<LocatedDefinition<?>> find(DefinitionKey key);

    /**
     * Returns every candidate visible to the current owner.
     *
     * <p>Candidates are limited to definitions owned by the current source's owner and that owner's direct
     * dependencies. Their relative order matches {@link #findAll(DefinitionKey)}.
     *
     * @param key identity to query
     * @return visible candidates in session declaration order
     */
    List<LocatedDefinition<?>> findAllVisible(DefinitionKey key);

    /**
     * Returns every parsed candidate for an identity, including definitions owned by sources that
     * are not visible to the current owner.
     *
     * @param key identity to query
     * @return all candidates in session declaration order
     */
    List<LocatedDefinition<?>> findAll(DefinitionKey key);

    /**
     * Returns every parsed definition in one handler type, regardless of its identity.
     *
     * <p>This is intended for strict cross-definition checks where a handler must inspect all
     * contributions of a type before applying any registration.
     *
     * @param typeDomain top-level handler type
     * @return all parsed definitions of the requested type in declaration order
     * @throws UnsupportedOperationException if the context does not support type-wide queries
     */
    default List<LocatedDefinition<?>> findAll(String typeDomain) {
        throw new UnsupportedOperationException(
                "This validation context does not expose complete type-domain queries");
    }

    /**
     * Checks whether at least one candidate is visible. This does not establish uniqueness.
     *
     * @param key definition identity
     * @return whether any visible candidate exists
     */
    boolean canReference(DefinitionKey key);

    /**
     * Requires a unique visible definition and records a diagnostic on failure. Missing,
     * inaccessible, and ambiguous references receive different diagnostic codes.
     *
     * @param key definition identity
     * @param relativeJsonPointer already escaped slash-prefixed suffix, one raw property name,
     *                            or {@code null} or empty for the current definition
     * @return whether exactly one candidate was visible
     */
    boolean requireDefinition(DefinitionKey key, String relativeJsonPointer);

    /**
     * Checks source file listings for the requested namespace and path; does not open the file.
     * In the built-in pipeline, the current owner and its direct dependencies are visible;
     * host-configured shared providers can also contribute assets, but not data.
     *
     * @param domain assets or data path prefix
     * @param location namespaced resource path
     * @return whether a visible source declaring the namespace lists the file
     */
    boolean resourceExists(ResourceDomain domain, ResourceLocation location);

    /**
     * Checks the factory registry selected by the requested kind.
     *
     * @param factoryType registry to inspect
     * @param factoryId registered factory ID
     * @return whether the registry contains the factory
     */
    boolean factoryAvailable(FactoryType factoryType, String factoryId);

    /**
     * Checks the registered factory object using {@link Class#isInstance(Object)}.
     *
     * @param factoryType registry to inspect
     * @param factoryId registered factory ID
     * @param capability runtime type the factory object must implement
     * @return whether a matching factory implements the capability
     */
    boolean factorySupports(FactoryType factoryType, String factoryId, Class<?> capability);

    /**
     * Checks a symbol against the host's reserved-symbol set.
     *
     * @param symbol symbol to look up
     * @return whether the symbol is reserved
     */
    boolean isReserved(String symbol);

    /**
     * Returns names reserved by the host for this build.
     *
     * @return reserved symbols
     */
    Set<String> reservedSymbols();

    /**
     * Describes a final registry entry at the current definition's location without applying it.
     *
     * @param registry target registry domain
     * @param id final registry entry ID
     * @return a claim carrying the current definition's identity and source provenance
     * @throws IllegalStateException if the current definition has no identity
     */
    RegistryClaim claim(String registry, ResourceLocation id);

    /**
     * Describes a registry claim at a nested source location without applying it.
     *
     * @param registry target registry domain
     * @param id final registry entry ID
     * @param relativeJsonPointer already escaped slash-prefixed suffix, one raw property name,
     *                            or {@code null} or empty for the current definition
     * @return the claim with the resolved pointer
     * @throws IllegalStateException if the current definition has no identity
     */
    default RegistryClaim claimAt(String registry, ResourceLocation id, String relativeJsonPointer) {
        LocatedDefinition<?> definition = currentDefinition();
        if (definition.key() == null) {
            throw new IllegalStateException("a registry claim requires a definition identity");
        }
        return new RegistryClaim(
                registry,
                id,
                source(),
                sourceOrder(),
                definition.key(),
                definition.logicalPath(),
                JsonPointers.append(definition.jsonPointer(), relativeJsonPointer)
        );
    }

    /**
     * Adds an error for the current definition. Strict preparation can reject apply on this basis.
     *
     * @param code machine-readable diagnostic category
     * @param relativeJsonPointer already escaped slash-prefixed suffix, one raw property name,
     *                            or {@code null} or empty for the current definition
     * @param message nonblank diagnostic detail
     * @param suggestion optional remediation, or {@code null}
     */
    void error(Code code, String relativeJsonPointer, String message, String suggestion);

    /**
     * Adds a nonblocking validation diagnostic for the current definition.
     *
     * @param code machine-readable diagnostic category
     * @param relativeJsonPointer already escaped slash-prefixed suffix, one raw property name,
     *                            or {@code null} or empty for the current definition
     * @param message nonblank diagnostic detail
     * @param suggestion optional remediation, or {@code null}
     */
    void warning(Code code, String relativeJsonPointer, String message, String suggestion);

    /**
     * Top-level source directory used by a resource lookup.
     */
    enum ResourceDomain {
        /** Client asset paths below the assets directory. */
        ASSETS,
        /** Data paths below the data directory. */
        DATA
    }

    /**
     * Factory registry selected for validation.
     */
    enum FactoryType {
        /** Block factory registry. */
        BLOCK,
        /** Item factory registry. */
        ITEM,
        /** Block-entity factory registry. */
        BLOCK_ENTITY,
        /** Generic object factory registry. */
        GENERIC
    }
}
