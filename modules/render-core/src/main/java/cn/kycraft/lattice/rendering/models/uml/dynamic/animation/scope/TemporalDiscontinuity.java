package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/** Why interpolation across two temporal steps must not be treated as continuous. */
public enum TemporalDiscontinuity {
    /**
     * Ordinary continuous advance.
     */
    NONE,
    /**
     * Pause or resume control transition without a time jump.
     */
    CONTROL,
    /**
     * Explicit jump to another timeline position without interpolation across the jump.
     */
    SEEK
}
