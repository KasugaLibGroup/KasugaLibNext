package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Immutable state read by target evaluators after a scope step has committed.
 *
 * <p>The context contains logical state only. Render interpolation and platform frame data are
 * deliberately absent.
 *
 * @param revision non-negative revision of the published scope snapshot
 * @param timeStep logical transition that was evaluated
 * @param rootTimeline root timeline state after the step
 * @param inputs inputs and triggers captured for the step
 * @param activePlaybacks playback views; despite the name, these may include inactive entries
 * @param playbackTimes resolved playback times after the step
 */
public record TargetEvaluationContext(
        long revision,
        TemporalStep timeStep,
        RootTimelineSnapshot rootTimeline,
        ScopeInputSnapshot inputs,
        List<PlaybackView> activePlaybacks,
        List<PlaybackTimeResolution> playbackTimes
) {

    /**
     * Creates a context without playback-time resolutions.
     *
     * @param revision non-negative revision of the published scope snapshot
     * @param timeStep logical transition that was evaluated
     * @param rootTimeline root timeline state after the step
     * @param inputs inputs and triggers captured for the step
     * @param activePlaybacks playback views, copied in list order
     * @throws IllegalArgumentException if the revision is negative
     * @throws NullPointerException if any reference argument or playback view is null
     */
    public TargetEvaluationContext(
            long revision,
            TemporalStep timeStep,
            RootTimelineSnapshot rootTimeline,
            ScopeInputSnapshot inputs,
            List<PlaybackView> activePlaybacks
    ) {
        this(revision, timeStep, rootTimeline, inputs, activePlaybacks, List.of());
    }

    /**
     * Creates a context and copies both playback lists in their supplied order.
     *
     * @throws IllegalArgumentException if the revision is negative
     * @throws NullPointerException if any reference argument or list element is null
     */
    public TargetEvaluationContext {
        if (revision < 0) {
            throw new IllegalArgumentException("revision must be non-negative");
        }
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(rootTimeline, "rootTimeline");
        Objects.requireNonNull(inputs, "inputs");
        activePlaybacks = List.copyOf(Objects.requireNonNull(activePlaybacks, "activePlaybacks"));
        playbackTimes = List.copyOf(Objects.requireNonNull(playbackTimes, "playbackTimes"));
    }
}
