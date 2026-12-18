package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Platform-neutral identity of one render frame.
 *
 * @param id platform frame identifier
 */
public record RenderFrameToken(Object id) {

    /**
     * Creates a token from an equality-comparable platform identifier. Reuse equal tokens
     * for repeated sampling calls in the same frame and use unequal tokens across frames.
     *
     * @param id non-null frame identifier
     * @throws IllegalArgumentException if the identifier is a blank string
     */
    public RenderFrameToken {
        Objects.requireNonNull(id, "id");
        if (id instanceof String text && text.isBlank()) {
            throw new IllegalArgumentException("render frame token must not be blank");
        }
    }
}
