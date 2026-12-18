package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Derives source samples for a committed step, retaining both sides of its first forward loop boundary. */
public final class LoopAwareSampleTimes {

    private LoopAwareSampleTimes() {}

    /**
     * Maps the sample times from {@link #forStep} in their returned order.
     *
     * @param <T> mapped sample type
     * @param context committed evaluation context
     * @param clockDuration non-negative clock duration in seconds
     * @param loop whether forward sampling wraps clock time
     * @param sourceDuration non-negative source duration in seconds
     * @param mapper non-null function applied to each sample
     * @return an unmodifiable list of mapped samples
     */
    public static <T> List<T> map(
            TargetEvaluationContext context,
            double clockDuration,
            boolean loop,
            double sourceDuration,
            Function<SampleTime, T> mapper
    ) {
        Objects.requireNonNull(mapper, "mapper");
        return forStep(context, clockDuration, loop, sourceDuration).stream()
                .map(mapper)
                .toList();
    }

    /**
     * Uses the context's first playback resolution. No playback yields an empty list; a discontinuity
     * samples only the current time. Otherwise returns the previous sample, both sides of the first
     * forward loop crossing if present, and the current sample, in that order.
     *
     * @param context committed evaluation context
     * @param clockDuration finite, non-negative clock duration in seconds
     * @param loop whether a positive-duration clock wraps
     * @param sourceDuration finite, non-negative source length in seconds used to clamp sampling
     * @return an immutable list of sample times
     * @throws IllegalArgumentException if a duration or emitted sample time is invalid
     */
    public static List<SampleTime> forStep(
            TargetEvaluationContext context,
            double clockDuration,
            boolean loop,
            double sourceDuration
    ) {
        Objects.requireNonNull(context, "context");
        requireNonNegative(clockDuration, "clockDuration");
        requireNonNegative(sourceDuration, "sourceDuration");
        if (context.playbackTimes().isEmpty()) {
            return List.of();
        }

        PlaybackTimeResolution times = context.playbackTimes().getFirst();
        List<SampleTime> samples = new ArrayList<>();
        if (context.timeStep().discontinuity() != TemporalDiscontinuity.NONE) {
            samples.add(sampleAt(times.currentUnwrappedSourceTime(), clockDuration, loop, sourceDuration));
            return List.copyOf(samples);
        }

        double previous = times.previousUnwrappedSourceTime();
        double current = times.currentUnwrappedSourceTime();
        samples.add(sampleAt(previous, clockDuration, loop, sourceDuration));
        if (loop && clockDuration > 0.0 && current > previous) {
            double boundary = (Math.floor(previous / clockDuration) + 1.0) * clockDuration;
            if (boundary <= current) {
                samples.add(new SampleTime(boundary, Math.min(clockDuration, sourceDuration)));
                samples.add(new SampleTime(boundary, 0.0));
            }
        }
        samples.add(sampleAt(current, clockDuration, loop, sourceDuration));
        return List.copyOf(samples);
    }

    private static SampleTime sampleAt(
            double rawTime,
            double clockDuration,
            boolean loop,
            double sourceDuration
    ) {
        double normalized = loop && clockDuration > 0.0
                ? rawTime % clockDuration
                : Math.min(rawTime, clockDuration);
        return new SampleTime(rawTime, Math.min(normalized, sourceDuration));
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }

    /**
     * Pairs an unwrapped clock position with the normalized source position.
     *
     * @param rawTime unwrapped clock time in seconds
     * @param sourceTime normalized source time in seconds
     */
    public record SampleTime(double rawTime, double sourceTime) {
        /**
         * Creates a pair of finite, non-negative times.
         *
         * @param rawTime unwrapped clock time in seconds
         * @param sourceTime normalized source time in seconds
         * @throws IllegalArgumentException if either time is negative or not finite
         */
        public SampleTime {
            requireNonNegative(rawTime, "rawTime");
            requireNonNegative(sourceTime, "sourceTime");
        }
    }
}
