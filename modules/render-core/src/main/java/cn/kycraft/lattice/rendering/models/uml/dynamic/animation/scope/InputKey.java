package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Stable, typed key for one runtime animation input.
 *
 * @param <T> value type
 * @param id stable logical input ID
 * @param type runtime type token
 */
public record InputKey<T>(String id, Class<T> type) {

    /**
     * Creates a key whose identity includes both the input ID and its value type.
     *
     * @param id non-null, non-blank logical input ID
     * @param type non-null runtime type token
     * @throws IllegalArgumentException if the ID is blank
     */
    public InputKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        if (id.isBlank()) {
            throw new IllegalArgumentException("input key id must not be blank");
        }
    }
}
