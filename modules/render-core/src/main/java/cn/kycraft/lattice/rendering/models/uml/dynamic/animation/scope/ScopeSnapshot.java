package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Immutable state committed by one successful logical step.
 *
 * @param revision positive publication revision
 * @param timeStep logical step represented by this publication
 * @param rootTimeline committed root timeline snapshot for the step
 * @param inputs input values and triggers available during the step
 * @param playbacks post-step playback resolutions, including inactive entries
 */
public record ScopeSnapshot(
        long revision,
        TemporalStep timeStep,
        RootTimelineSnapshot rootTimeline,
        ScopeInputSnapshot inputs,
        List<PlaybackTimeResolution> playbacks
) {

    /**
     * Creates a snapshot and copies the playback list in its supplied order.
     *
     * @throws IllegalArgumentException if the revision is not positive
     * @throws NullPointerException if a reference argument or playback list element is null
     */
    public ScopeSnapshot {
        if (revision <= 0) {
            throw new IllegalArgumentException("revision must be positive");
        }
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(rootTimeline, "rootTimeline");
        Objects.requireNonNull(inputs, "inputs");
        playbacks = List.copyOf(Objects.requireNonNull(playbacks, "playbacks"));
    }
}
