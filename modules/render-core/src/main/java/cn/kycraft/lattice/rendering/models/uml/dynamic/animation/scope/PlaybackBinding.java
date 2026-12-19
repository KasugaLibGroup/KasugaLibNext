package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Immutable mapping from a placement window on the parent timeline to a source window on the
 * child timeline. A placement may start before the current root time; this lets a controller
 * resume a clip from a committed midpoint without inventing a second clock.
 *
 * <p>The two ranges and the speed are independent. This type validates their values but never
 * derives one field from another.
 *
 * @param placementStart parent-local start in seconds; may be negative
 * @param placementDuration positive length of the parent placement in seconds
 * @param sourceStart non-negative child source start in seconds
 * @param sourceDuration positive length of the child source range in seconds
 * @param speed non-negative rate of source seconds per placement second
 * @param boundaryPolicy policy for resolving source time at the source boundary
 */
public record PlaybackBinding(
        double placementStart,
        double placementDuration,
        double sourceStart,
        double sourceDuration,
        double speed,
        PlaybackBoundaryPolicy boundaryPolicy
) {

    /**
     * Validates the individual fields without deriving one range from the other.
     *
     * @param placementStart finite placement start in parent-local seconds
     * @param placementDuration positive finite placement duration in seconds
     * @param sourceStart finite, non-negative source start in seconds
     * @param sourceDuration positive finite source duration in seconds
     * @param speed finite, non-negative playback rate
     * @param boundaryPolicy non-null source boundary policy
     * @throws IllegalArgumentException if a numeric argument is outside its accepted range
     */
    public PlaybackBinding {
        requireFinite(placementStart, "placementStart");
        requirePositiveFinite(placementDuration, "placementDuration");
        requireFiniteNonNegative(sourceStart, "sourceStart");
        requirePositiveFinite(sourceDuration, "sourceDuration");
        if (!Double.isFinite(speed) || speed < 0.0) {
            throw new IllegalArgumentException("speed must be finite and non-negative");
        }
        Objects.requireNonNull(boundaryPolicy, "boundaryPolicy");
    }

    /**
     * Returns the exclusive end of the parent-local placement window in seconds.
     */
    public double placementEnd() {
        return placementStart + placementDuration;
    }

    /**
     * Returns the end of the child source window in seconds, before applying the boundary policy.
     */
    public double sourceEnd() {
        return sourceStart + sourceDuration;
    }

    /**
     * Replaces the playback rate, leaving both windows unchanged.
     *
     * @param newSpeed finite, non-negative rate
     * @return the updated binding
     */
    public PlaybackBinding withSpeed(double newSpeed) {
        return new PlaybackBinding(
                placementStart,
                placementDuration,
                sourceStart,
                sourceDuration,
                newSpeed,
                boundaryPolicy);
    }

    /**
     * Moves the placement window without resizing it or changing the source range.
     *
     * @param newPlacementStart finite parent-local start time in seconds
     * @return the updated binding
     */
    public PlaybackBinding withPlacementStart(double newPlacementStart) {
        return new PlaybackBinding(
                newPlacementStart,
                placementDuration,
                sourceStart,
                sourceDuration,
                speed,
                boundaryPolicy);
    }

    /**
     * Moves the child source window without resizing it or changing the placement.
     *
     * @param newSourceStart finite, non-negative source start in seconds
     * @return the updated binding
     */
    public PlaybackBinding withSourceStart(double newSourceStart) {
        return new PlaybackBinding(
                placementStart,
                placementDuration,
                newSourceStart,
                sourceDuration,
                speed,
                boundaryPolicy);
    }

    /**
     * Replaces the policy without editing either window or the rate.
     *
     * @param newBoundaryPolicy non-null source boundary policy
     * @return the updated binding
     */
    public PlaybackBinding withBoundaryPolicy(PlaybackBoundaryPolicy newBoundaryPolicy) {
        return new PlaybackBinding(
                placementStart,
                placementDuration,
                sourceStart,
                sourceDuration,
                speed,
                newBoundaryPolicy);
    }

    private static void requireFiniteNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    private static void requirePositiveFinite(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and positive");
        }
    }
}
