package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import java.util.Objects;

/**
 * Applies committed controller output to the host. This is separate from the logical advance:
 * a failed writeback can be rolled back on the host without undoing the committed scope revision.
 * @param <T> host element type
 * @param <O> controller output type
 */
@FunctionalInterface
public interface ProxyWritebackPort<T, O> {

    /**
     * Default no-op checkpoint; it does not restore host state.
     */
    ProxyWritebackCheckpoint NONE = () -> {
    };

    /**
     * Applies a non-null controller output to the host after the logical advance.
     * @param element host receiving the output
     * @param output committed controller output; the session skips writeback for null output
     */
    void writeback(T element, O output);

    /**
     * Captures the host state needed to roll back a partial writeback. Override this method
     * when writeback can make changes before throwing; the default does not capture state.
     * @param element host whose state will be changed
     * @return rollback handle for this writeback attempt
     * @throws NullPointerException if the default implementation receives a null host
     */
    default ProxyWritebackCheckpoint beginWriteback(T element) {
        Objects.requireNonNull(element, "element");
        return NONE;
    }
}
