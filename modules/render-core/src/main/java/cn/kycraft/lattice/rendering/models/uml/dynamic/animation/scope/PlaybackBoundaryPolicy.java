package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/** Strategy applied when the source range reaches its end. */
public enum PlaybackBoundaryPolicy {
    /**
     * Clamp to the final sample and mark playback inactive and complete at the source end.
     */
    STOP,
    /**
     * Hold the source endpoint while the parent placement remains active.
     */
    HOLD_LAST,
    /**
     * Wrap to the source start on each source-duration boundary.
     */
    REPEAT,
    /**
     * Reverse at each source-duration boundary, alternating the direction of source sampling.
     */
    PING_PONG
}
