package cn.kycraft.lattice.core.resource.lifecycle;

/** Publication objects are reached through a single ResourceGeneration. MC side effects are not rollbackable. */
public interface PreparedConsumerBatch extends AutoCloseable {
    Object value();
    default void publish() throws Exception {}
    /** Revoke new calls immediately, even while old readers still retain leases. */
    default void retire() {}
    /**
     * Releases prepared resources, including for abandoned replacements. Do not assume publication
     * or retirement ran first. Closing does not roll back Minecraft side effects that already
     * occurred.
     *
     * @throws Exception if resource release fails
     */
    @Override void close() throws Exception;
}
