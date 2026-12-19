package cn.kycraft.lattice.registration.data_driven.pipeline;

/**
 * Policy for one multi-source data-driven build session.
 */
public enum BuildOptions {
    /**
     * Preserve the historical tolerant loader behavior.
     */
    LEGACY,

    /**
     * Reject the whole session before apply when structure, references, or registry claims are unsafe.
     */
    STRICT;

    /**
     * Tests whether blocking preparation diagnostics reject the session before apply.
     *
     * @return {@code true} for {@link #STRICT}, {@code false} for {@link #LEGACY}
     */
    public boolean isStrict() {
        return this == STRICT;
    }
}
