package cn.kycraft.lattice.scripting.resource;

/**
 * Security guarantees verified for a script engine and its exposed host APIs.
 *
 * <p>Each flag describes one required capability. {@link #supportsUntrusted()} returns true only
 * when every flag is true, so partial guarantees are not treated as sufficient for untrusted code.
 *
 * @param hostIsolation the host API exposes no unintended host objects or calls
 * @param fileIsolation file access is restricted to the engine's declared scope
 * @param networkIsolation network access is restricted or unavailable
 * @param boundedExecution script execution can be interrupted or limited
 * @param boundedMemory script memory use has an enforced limit
 * @param cancellable running script work can be cancelled
 */
public record ScriptSafetyCapabilities(boolean hostIsolation, boolean fileIsolation, boolean networkIsolation,
                                        boolean boundedExecution, boolean boundedMemory, boolean cancellable) {
    /** Capability set used when an engine has not supplied verified security evidence. */
    public static final ScriptSafetyCapabilities UNVERIFIED = new ScriptSafetyCapabilities(false, false, false, false, false, false);

    /**
     * Checks whether the capabilities satisfy the runtime's untrusted-script policy.
     *
     * @return true only when host, file, network, execution, memory, and cancellation guarantees are all enabled
     */
    public boolean supportsUntrusted() { return hostIsolation && fileIsolation && networkIsolation && boundedExecution && boundedMemory && cancellable; }
}
