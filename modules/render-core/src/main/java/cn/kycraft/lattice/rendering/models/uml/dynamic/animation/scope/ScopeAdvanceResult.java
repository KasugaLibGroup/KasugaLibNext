package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Observable result of a scope advance or control request. An aborted request may
 * contain steps published before the failure.
 *
 * @param scopeId scope that processed the request
 * @param steps successfully published steps in publication order
 * @param firstRevision revision of the first published step, or the prior revision if none published
 * @param lastRevision revision of the last published step, or the prior revision if none published
 * @param droppedSteps steps omitted by the timeline plan's catch-up limit
 * @param paused whether the root timeline is paused after the request
 * @param closed whether the scope is closed after the request
 * @param aborted whether the request stopped before completing
 * @param failure recorded exception, or {@code null} when no cause was supplied
 */
public record ScopeAdvanceResult(
        UUID scopeId,
        List<TemporalStep> steps,
        long firstRevision,
        long lastRevision,
        int droppedSteps,
        boolean paused,
        boolean closed,
        boolean aborted,
        @Nullable RuntimeException failure
) {

    /**
     * Creates a result without recording a failure exception.
     *
     * @param scopeId scope that processed the request
     * @param steps successfully published steps in publication order
     * @param firstRevision revision of the first published step, or the prior revision if none published
     * @param lastRevision revision of the last published step, or the prior revision if none published
     * @param droppedSteps steps omitted by the timeline plan's catch-up limit
     * @param paused whether the root timeline is paused after the request
     * @param closed whether the scope is closed after the request
     * @param aborted whether the request stopped before completing
     * @throws NullPointerException if the step list or an element is null
     */
    public ScopeAdvanceResult(
            UUID scopeId,
            List<TemporalStep> steps,
            long firstRevision,
            long lastRevision,
            int droppedSteps,
            boolean paused,
            boolean closed,
            boolean aborted
    ) {
        this(scopeId, steps, firstRevision, lastRevision, droppedSteps,
                paused, closed, aborted, null);
    }

    /**
     * Creates a result and copies the published step list.
     *
     * @throws NullPointerException if the step list or an element is null
     * @throws IllegalArgumentException if a failure is supplied for a non-aborted result
     */
    public ScopeAdvanceResult {
        steps = List.copyOf(steps);
        if (!aborted && failure != null) {
            throw new IllegalArgumentException(
                    "a successful scope result cannot carry a failure");
        }
    }
}
