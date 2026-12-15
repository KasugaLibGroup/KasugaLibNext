package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

/**
 * Optional render interpolation policy. Simulation ticks and gameplay state are never throttled.
 * A model must be both distant and small to qualify for reduced sampling.
 */
public record AnimationLod(float distance, float screenFraction, int interval) {
    public static final AnimationLod EVERY_FRAME = new AnimationLod(0, 1, 1);

    public AnimationLod {
        if (!Float.isFinite(distance) || distance < 0 || !Float.isFinite(screenFraction)
                || screenFraction <= 0 || screenFraction > 1 || interval < 1) {
            throw new IllegalArgumentException("Expected distance >= 0, screen fraction in (0, 1] and interval >= 1");
        }
    }

    public boolean reduced(double distanceSquared, double projectedFraction) {
        return interval > 1 && distanceSquared >= (double) distance * distance
                && projectedFraction > 0 && projectedFraction <= screenFraction;
    }

    /** All views share one sample. A close view also vetoes throttling on the next frame. */
    public static final class Tracker {
        private long observed = Long.MIN_VALUE;
        private long sampled;
        private boolean near;
        private boolean due;

        public boolean observe(long frame, AnimationLod policy, boolean reduced) {
            if (frame != observed) {
                due = frame != observed + 1 || near || !reduced || frame - sampled >= policy.interval();
                if (due) sampled = frame;
                observed = frame;
                near = false;
            }
            near |= !reduced;
            return due;
        }
    }
}
