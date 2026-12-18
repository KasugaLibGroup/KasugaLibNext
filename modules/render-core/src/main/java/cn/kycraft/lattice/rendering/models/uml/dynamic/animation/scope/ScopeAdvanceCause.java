package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/** Reason a host asked an animation scope to advance. */
public enum ScopeAdvanceCause {
    /**
     * Advance driven by a game tick.
     */
    GAME_TICK,
    /**
     * Advance labelled by the host as a synchronization step.
     */
    HOST_SYNC,
    /**
     * Advance explicitly requested by the caller.
     */
    MANUAL,
    /**
     * Control step that pauses the root timeline.
     */
    PAUSE,
    /**
     * Control step that resumes the root timeline.
     */
    RESUME,
    /**
     * Control step that jumps to a requested timeline position.
     */
    SEEK
}
