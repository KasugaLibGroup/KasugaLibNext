package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Staged root timeline result. Nothing is authoritative until {@link RootTimeline#commit} succeeds.
 *
 * @param steps logical steps in commit order
 * @param snapshot proposed root state after the plan
 * @param droppedSteps number of fixed steps omitted by the catch-up limit
 */
public record RootTimelinePlan(
        List<TemporalStep> steps,
        RootTimelineSnapshot snapshot,
        int droppedSteps
) {

    /**
     * Creates a plan and copies the step list without replaying it.
     *
     * @throws NullPointerException if the snapshot, step list, or a step is null
     * @throws IllegalArgumentException if the dropped-step count is negative
     */
    public RootTimelinePlan {
        steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        Objects.requireNonNull(snapshot, "snapshot");
        if (droppedSteps < 0) {
            throw new IllegalArgumentException("droppedSteps must be non-negative");
        }
    }
}
