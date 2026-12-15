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
    String hostModId();

    SourceDescriptor source();

    int sourceOrder();

    LocatedDefinition<?> currentDefinition();

    Set<String> directDependencies();

    Optional<LocatedDefinition<?>> find(DefinitionKey key);

    /**
     * Returns every candidate visible to the current owner.
     *
     * <p>Candidates are limited to definitions owned by the current source and its direct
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
     */
    default List<LocatedDefinition<?>> findAll(String typeDomain) {
        throw new UnsupportedOperationException(
                "This validation context does not expose complete type-domain queries");
    }

    boolean canReference(DefinitionKey key);

    boolean requireDefinition(DefinitionKey key, String relativeJsonPointer);

    boolean resourceExists(ResourceDomain domain, ResourceLocation location);

    boolean factoryAvailable(FactoryType factoryType, String factoryId);

    boolean factorySupports(FactoryType factoryType, String factoryId, Class<?> capability);

    boolean isReserved(String symbol);

    Set<String> reservedSymbols();

    RegistryClaim claim(String registry, ResourceLocation id);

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

    void error(Code code, String relativeJsonPointer, String message, String suggestion);

    void warning(Code code, String relativeJsonPointer, String message, String suggestion);

    enum ResourceDomain {
        ASSETS,
        DATA
    }

    enum FactoryType {
        BLOCK,
        ITEM,
        BLOCK_ENTITY,
        GENERIC
    }
}
