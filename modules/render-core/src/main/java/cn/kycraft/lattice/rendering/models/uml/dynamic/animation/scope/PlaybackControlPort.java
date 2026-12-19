package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;

/** Narrow host-facing controls for playback instances owned by one scope. */
public interface PlaybackControlPort {

    /**
     * Registers a playback whose placement is relative to the root timeline.
     *
     * @param definitionId playback definition ID
     * @param binding placement and source-time binding
     * @return allocated instance ID
     */
    PlaybackInstanceId addRoot(String definitionId, PlaybackBinding binding);

    /**
     * Registers a playback whose placement is relative to a parent's resolved time.
     *
     * @param parentId existing parent instance
     * @param definitionId playback definition ID
     * @param binding placement and source-time binding
     * @return allocated instance ID
     */
    PlaybackInstanceId addChild(
            PlaybackInstanceId parentId,
            String definitionId,
            PlaybackBinding binding);

    /**
     * Removes an instance and its descendants.
     *
     * @param rootId existing subtree root
     */
    void stopSubtree(PlaybackInstanceId rootId);

    /**
     * Pauses an instance and its descendants.
     *
     * @param rootId existing subtree root
     */
    void pauseSubtree(PlaybackInstanceId rootId);

    /**
     * Resumes an instance and its descendants.
     *
     * @param rootId existing subtree root
     */
    void resumeSubtree(PlaybackInstanceId rootId);

    /**
     * Changes a playback's source time multiplier.
     *
     * @param id existing playback instance
     * @param speed finite non-negative source time multiplier
     */
    void setSpeed(PlaybackInstanceId id, double speed);

    /**
     * Changes how a playback handles the end of its source range.
     *
     * @param id existing playback instance
     * @param policy new source boundary policy
     */
    void setBoundaryPolicy(PlaybackInstanceId id, PlaybackBoundaryPolicy policy);

    /**
     * Moves a playback to a source-local time, if supported by the port.
     *
     * @param id existing playback instance
     * @param sourceTime finite non-negative source time in seconds
     * @throws UnsupportedOperationException in the default implementation
     */
    default void seek(PlaybackInstanceId id, double sourceTime) {
        throw new UnsupportedOperationException("seek is not supported by this playback port");
    }

    /**
     * Replaces the definition of an existing playback.
     *
     * @param id existing playback instance
     * @param definitionId replacement definition ID
     */
    void replace(PlaybackInstanceId id, String definitionId);

    /**
     * Replaces a definition and optionally applies a replacement binding. The default
     * implementation delegates to the two-argument overload and ignores the binding.
     *
     * @param id existing playback instance
     * @param definitionId replacement definition ID
     * @param binding replacement time binding for ports that support it
     */
    default void replace(
            PlaybackInstanceId id,
            String definitionId,
            PlaybackBinding binding
    ) {
        replace(id, definitionId);
    }

    /**
     * Reads a registered instance's current state.
     *
     * @param id playback instance to look up
     * @return immutable instance state
     */
    PlaybackInstanceState state(PlaybackInstanceId id);

    /**
     * Reads playback metadata for the scope. A managed scope includes resolved
     * time and status at its current root time, including entries that are inactive.
     *
     * @return views of the registered playbacks
     */
    List<PlaybackView> views();

    /**
     * Captures registry state for later restoration, if supported.
     *
     * @return immutable registry snapshot
     * @throws UnsupportedOperationException in the default implementation
     */
    default PlaybackRegistrySnapshot snapshot() {
        throw new UnsupportedOperationException("playback snapshots are not supported");
    }

    /**
     * Restores captured registry state, if supported.
     *
     * @param snapshot registry state to restore
     * @throws UnsupportedOperationException in the default implementation
     */
    default void restore(PlaybackRegistrySnapshot snapshot) {
        throw new UnsupportedOperationException("playback restore is not supported");
    }
}
