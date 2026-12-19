package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Typed key for frame-domain values that do not participate in logical animation state.
 *
 * @param <T> value type
 *
 * @param id stable key ID
 * @param type runtime type token
 */
public record FrameInputKey<T>(String id, Class<T> type) {

    /**
     * Creates a key whose identity includes both its ID and its value type.
     *
     * @param id non-null, non-blank frame input ID
     * @param type non-null runtime type token
     * @throws IllegalArgumentException if the ID is blank
     */
    public FrameInputKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        if (id.isBlank()) {
            throw new IllegalArgumentException("frame input id must not be blank");
        }
    }
}
