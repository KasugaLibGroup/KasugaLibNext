package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Stable key for a one-shot runtime trigger.
 *
 * @param id stable trigger ID
 */
public record InputTriggerKey(String id) {

    /**
     * Creates a one-shot trigger key identified by its exact string ID.
     *
     * @param id non-null, non-blank trigger ID
     * @throws IllegalArgumentException if the ID is blank
     */
    public InputTriggerKey {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("trigger key id must not be blank");
        }
    }
}
