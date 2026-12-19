package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/** Rollback handle for a partially applied element writeback. */
@FunctionalInterface
public interface ProxyWritebackCheckpoint {

    /**
     * No-op checkpoint for callers with no host state to restore.
     */
    ProxyWritebackCheckpoint NONE = () -> {
    };

    /**
     * Restores the captured host state after writeback fails. This does not rewind logical time
     * or the committed revision; the session suppresses rollback exceptions on the writeback failure.
     */
    void rollback();
}
