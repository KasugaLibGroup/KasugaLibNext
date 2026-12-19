package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;
import java.util.Optional;

/**
 * Local time derived for one playback instance during one logical step.
 *
 * <p>Unwrapped source time is retained for event scanning. Source local time is the value passed
 * to content sampling after the selected boundary policy.
 *
 * @param instanceId playback instance identity
 * @param definitionId source definition identity
 * @param parentId parent instance, or empty for a root placement
 * @param previousParentLocalTime previous parent-local time in seconds
 * @param currentParentLocalTime current parent-local time in seconds
 * @param previousSourceLocalTime previous source time in seconds after the boundary policy
 * @param currentSourceLocalTime current source time in seconds after the boundary policy
 * @param previousUnwrappedSourceTime previous source time in seconds before the boundary policy
 * @param currentUnwrappedSourceTime current source time in seconds before the boundary policy
 * @param active whether the instance is eligible to be sampled at the current step
 * @param loopCrossings number of crossed repeat or ping-pong boundaries
 * @param direction current source traversal direction, one forward or minus one backward
 * @param completed whether placement, its parent, or a stopping source boundary has completed
 */
public record PlaybackTimeResolution(
        PlaybackInstanceId instanceId,
        String definitionId,
        Optional<PlaybackInstanceId> parentId,
        double previousParentLocalTime,
        double currentParentLocalTime,
        double previousSourceLocalTime,
        double currentSourceLocalTime,
        double previousUnwrappedSourceTime,
        double currentUnwrappedSourceTime,
        boolean active,
        long loopCrossings,
        int direction,
        boolean completed
) {

    /**
     * Creates a resolved step with finite times, a non-negative boundary count and direction of one or minus one.
     */
    public PlaybackTimeResolution {
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(definitionId, "definitionId");
        Objects.requireNonNull(parentId, "parentId");
        requireFinite(previousParentLocalTime, "previousParentLocalTime");
        requireFinite(currentParentLocalTime, "currentParentLocalTime");
        requireFinite(previousSourceLocalTime, "previousSourceLocalTime");
        requireFinite(currentSourceLocalTime, "currentSourceLocalTime");
        requireFinite(previousUnwrappedSourceTime, "previousUnwrappedSourceTime");
        requireFinite(currentUnwrappedSourceTime, "currentUnwrappedSourceTime");
        if (loopCrossings < 0) {
            throw new IllegalArgumentException("loopCrossings must be non-negative");
        }
        if (direction != -1 && direction != 1) {
            throw new IllegalArgumentException("direction must be -1 or 1");
        }
    }

    /**
     * Returns this playback instance's identity.
     */
    public PlaybackInstanceId id() {
        return instanceId;
    }

    /**
     * Returns the previous parent-local time in seconds.
     */
    public double previousParentLocal() {
        return previousParentLocalTime;
    }

    /**
     * Returns the current parent-local time in seconds.
     */
    public double currentParentLocal() {
        return currentParentLocalTime;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
