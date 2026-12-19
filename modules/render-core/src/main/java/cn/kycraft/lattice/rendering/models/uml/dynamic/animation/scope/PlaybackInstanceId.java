package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;
import java.util.UUID;

/**
 * Stable identity of one playback instance within one authority scope.
 *
 * @param authorityScopeId scope that allocates the sequence
 * @param sequence positive sequence within that scope
 */
public record PlaybackInstanceId(UUID authorityScopeId, long sequence) {

    /**
     * Creates a scoped playback identity.
     *
     * @throws NullPointerException if the scope ID is null
     * @throws IllegalArgumentException if the sequence is not positive
     */
    public PlaybackInstanceId {
        Objects.requireNonNull(authorityScopeId, "authorityScopeId");
        if (sequence <= 0) {
            throw new IllegalArgumentException("sequence must be positive");
        }
    }
}
