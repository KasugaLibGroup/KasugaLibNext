package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import java.util.Objects;
import java.util.UUID;

/**
 * Explicit identity of one attach attempt, independent of the element or definition.
 * @param value UUID used for equality and runtime lookup
 */
public record ProxyAttachToken(UUID value) {

    /**
     * Wraps a UUID without changing it.
     * @throws NullPointerException if the UUID is null
     */
    public ProxyAttachToken {
        value = Objects.requireNonNull(value, "value");
    }

    /**
     * Creates a token for a new attach attempt.
     * @return token backed by a newly generated random UUID
     */
    public static ProxyAttachToken random() {
        return new ProxyAttachToken(UUID.randomUUID());
    }

    /**
     * Reconstructs a token from a known UUID.
     * @param value UUID to preserve
     * @return token equal to any other token carrying that UUID
     */
    public static ProxyAttachToken of(UUID value) {
        return new ProxyAttachToken(value);
    }

    /**
     * Reconstructs a token from UUID text.
     * @param value text accepted by {@link UUID#fromString(String)}
     * @return token carrying the parsed UUID
     * @throws IllegalArgumentException if the UUID text is rejected
     */
    public static ProxyAttachToken parse(String value) {
        return of(UUID.fromString(value));
    }

    /**
     * Returns the canonical text of the underlying UUID, suitable for {@link #parse(String)}.
     * @return UUID text
     */
    @Override
    public String toString() {
        return value.toString();
    }
}
