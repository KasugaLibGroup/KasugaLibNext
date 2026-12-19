package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.LogicalPath;
import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * A final Minecraft registry entry a definition intends to occupy.
 *
 * @param registry       target registry/domain, for example {@code minecraft:block}
 * @param id             final registry id
 * @param source         source that supplied the definition
 * @param sourceOrder    source priority
 * @param definitionKey  handler-local definition identity
 * @param logicalPath    definition file
 * @param jsonPointer    definition location
 */
public record RegistryClaim(
        String registry,
        ResourceLocation id,
        SourceDescriptor source,
        int sourceOrder,
        DefinitionKey definitionKey,
        LogicalPath logicalPath,
        String jsonPointer
) {
    /**
     * Validates a claim and its source location.
     *
     * @throws NullPointerException if any reference component is null
     * @throws IllegalArgumentException if the registry is blank or source order is negative
     */
    public RegistryClaim {
        Objects.requireNonNull(registry, "registry");
        if (registry.isBlank()) throw new IllegalArgumentException("registry must not be blank");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(definitionKey, "definitionKey");
        Objects.requireNonNull(logicalPath, "logicalPath");
        Objects.requireNonNull(jsonPointer, "jsonPointer");
        if (sourceOrder < 0) throw new IllegalArgumentException("sourceOrder must not be negative");
    }

    /**
     * Returns the collision key without source provenance.
     *
     * @return the pair of registry domain and final entry ID
     */
    public RegistryKey registryKey() {
        return new RegistryKey(registry, id);
    }

    /**
     * Identity of one entry in one registry, independent of any declaring source.
     *
     * @param registry registry domain
     * @param id final entry ID
     */
    public record RegistryKey(String registry, ResourceLocation id) implements Comparable<RegistryKey> {
        /**
         * Creates a key from a registry and entry ID.
         *
         * @throws NullPointerException if either component is null
         */
        public RegistryKey {
            Objects.requireNonNull(registry, "registry");
            Objects.requireNonNull(id, "id");
        }

        /**
         * Orders keys lexically by registry, then by the full namespaced ID text.
         *
         * @param other key to compare with
         * @return a negative value, zero, or a positive value as this key sorts before, equals, or follows the other
         */
        @Override
        public int compareTo(RegistryKey other) {
            int registryOrder = registry.compareTo(other.registry);
            return registryOrder != 0 ? registryOrder : id.toString().compareTo(other.id.toString());
        }
    }
}
