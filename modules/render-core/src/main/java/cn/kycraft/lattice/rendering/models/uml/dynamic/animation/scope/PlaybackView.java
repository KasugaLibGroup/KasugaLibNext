package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Read-only playback state exposed to controllers.
 *
 * <p>{@code paused} is an explicit control state. {@code active} and {@code completed} describe
 * the playback instance's placement/source window and must not be inferred from {@code paused}.
 *
 * @param id playback instance ID
 * @param definitionId ID of the playback definition
 * @param parentId parent instance ID, or {@code null} for a root playback
 * @param localTime current source-local time in seconds
 * @param speed source-time multiplier
 * @param paused whether explicitly paused
 * @param active whether the resolved playback is active
 * @param completed whether the resolved playback has completed
 */
public record PlaybackView(
        PlaybackInstanceId id,
        String definitionId,
        PlaybackInstanceId parentId,
        double localTime,
        double speed,
        boolean paused,
        boolean active,
        boolean completed
) {

    /**
     * Creates a view without resolved lifecycle metadata. It sets {@code active} to
     * the inverse of {@code paused} and {@code completed} to {@code false}.
     *
     * @param id playback instance ID
     * @param definitionId ID of the playback definition
     * @param parentId parent instance ID, or {@code null} for a root playback
     * @param localTime current source-local time in seconds
     * @param speed source-time multiplier
     * @param paused whether explicitly paused
     */
    public PlaybackView(
            PlaybackInstanceId id,
            String definitionId,
            PlaybackInstanceId parentId,
            double localTime,
            double speed,
            boolean paused
    ) {
        this(id, definitionId, parentId, localTime, speed, paused, !paused, false);
    }
}
