package cn.kycraft.lattice.registration.data_driven.pipeline;

import java.util.Objects;

/**
 * Logical identity within one handler type domain.
 *
 * <p>This is intentionally separate from a Minecraft registry key: several handler types may claim
 * the same final registry entry.
 *
 * @param typeDomain nonblank handler domain
 * @param id nonblank logical identity within that domain
 */
public record DefinitionKey(String typeDomain, String id) implements Comparable<DefinitionKey> {
    /**
     * Validates both components without trimming or normalizing them.
     *
     * @param typeDomain handler domain
     * @param id logical identity
     * @throws NullPointerException if either component is null
     * @throws IllegalArgumentException if either component is blank
     */
    public DefinitionKey {
        typeDomain = requireNonBlank(typeDomain, "typeDomain");
        id = requireNonBlank(id, "id");
    }

    /**
     * Compares domain first, then identity, using case-sensitive string order.
     *
     * @param other key to compare with
     * @return a negative value, zero, or a positive value according to key order
     */
    @Override
    public int compareTo(DefinitionKey other) {
        int type = typeDomain.compareTo(other.typeDomain);
        return type != 0 ? type : id.compareTo(other.id);
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
