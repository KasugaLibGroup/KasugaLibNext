package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/** Public lifecycle state of one proxy session. */
public enum ProxyLifecycleState {
    /**
     * Attached session that has not yet started its visual subtree.
     */
    NEW,
    /**
     * Session that can accept a new game-time observation and advance its logical scope.
     */
    ACTIVE,
    /**
     * Quiesced session that retains its logical scope and can be resumed.
     */
    SUSPENDED,
    /**
     * Quiesced session awaiting resource recovery; replacement preserves the logical scope.
     */
    RESOURCE_WAIT,
    /**
     * Terminal state; the session cannot be reactivated.
     */
    CLOSED
}
