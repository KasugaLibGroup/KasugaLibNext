package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared playback clock. One host advances it once per tick; any number of targets sample its immutable
 * volatile snapshot. Controls and tick are serialized; sampling never writes or advances the clock.
 */
public final class AnimationTimeline {
    private static final Logger LOG = LoggerFactory.getLogger(AnimationTimeline.class);

    private volatile Snapshot snapshot;
    private final boolean owned;
    private final CopyOnWriteArrayList<ObserverRegistration> observers =
            new CopyOnWriteArrayList<>();

    /**
     * Creates an idle clock that its host advances with {@link #tick(float)}.
     */
    public AnimationTimeline() { this(false); }
    private AnimationTimeline(boolean owned) { this.owned = owned; }
    /** Creates a compatibility view whose ticks belong to an owning Scope adapter. */
    public static AnimationTimeline owned() { return new AnimationTimeline(true); }
    /**
     * Returns whether an owning adapter advances this clock rather than calls to {@link #tick(float)}.
     */
    public boolean isOwned() { return owned; }

    /**
     * Registers a listener for subsequent notifications, without an immediate replay. The callback
     * runs synchronously on the notifying thread, under the timeline lock, and may receive a
     * {@code null} snapshot or a state equal to the previous one.
     *
     * @param observer listener for published clock snapshots
     * @return a handle that unregisters this listener when closed
     */
    public AutoCloseable observe(Consumer<Snapshot> observer) {
        Objects.requireNonNull(observer, "observer");
        ObserverRegistration registration =
                new ObserverRegistration(observers, observer, new AtomicBoolean(true));
        observers.add(registration);
        return registration;
    }

    /**
     * Starts playback from zero at normal speed, replacing any prior snapshot.
     *
     * @param duration clip duration in seconds
     * @param loop whether sample time wraps at the clip duration
     * @throws IllegalArgumentException if the duration is negative or not finite
     */
    public synchronized void play(float duration, boolean loop) {
        if (!Float.isFinite(duration) || duration < 0)
            throw new IllegalArgumentException("Duration must be finite and non-negative");
        snapshot = new Snapshot(0, 0, duration, 1, loop, true);
        notifyObservers();
    }

    /**
     * Clears playback and notifies observers with a {@code null} snapshot.
     */
    public synchronized void stop() { snapshot = null; notifyObservers(); }
    /**
     * Returns the last published clock state, or {@code null} before playback starts or after it stops.
     */
    public Snapshot snapshot() { return snapshot; }
    /**
     * Returns whether the current snapshot is marked playing. A speed of zero does not pause it.
     */
    public boolean isPlaying() { var current = snapshot; return current != null && current.playing(); }
    /**
     * Returns the current elapsed time in seconds, or zero when idle. Looping time is not wrapped.
     */
    public double currentTime() { var current = snapshot; return current == null ? 0 : current.seconds(); }

    /**
     * Publishes an owning Scope's clock state without advancing or normalizing it.
     *
     * @param previous elapsed seconds at the start of the interpolation interval
     * @param seconds elapsed seconds at its end
     * @param duration clip duration in seconds
     * @param speed playback rate
     * @param loop whether clip-local sampling wraps
     * @param playing whether the Scope clock is active
     * @throws IllegalStateException if this is not an owned timeline
     */
    public synchronized void mirrorOwned(
            double previous,
            double seconds,
            float duration,
            float speed,
            boolean loop,
            boolean playing
    ) {
        if (!owned) {
            throw new IllegalStateException("Only an owned player may mirror its Scope clock");
        }
        snapshot = new Snapshot(previous, seconds, duration, speed, loop, playing);
        notifyObservers();
    }

    /**
     * Pauses at the current elapsed time and discards the previous interpolation interval.
     */
    public synchronized void pause() {
        if (snapshot != null) snapshot = snapshot.at(snapshot.seconds(), false);
        notifyObservers();
    }

    /**
     * Resumes an existing clock unless it is non-looping and already at its endpoint.
     */
    public synchronized void resume() {
        if (snapshot != null && (snapshot.loop() || snapshot.seconds() < snapshot.duration()))
            snapshot = snapshot.at(snapshot.seconds(), true);
        notifyObservers();
    }

    /**
     * Moves an existing clock without interpolating from the old position. Non-looping time is
     * clamped at the endpoint and stops there; seeking a paused clock does not resume it.
     *
     * @param seconds elapsed time in seconds, unwrapped for looping playback
     * @throws IllegalArgumentException if the time is negative or not finite, even when idle
     */
    public synchronized void seek(float seconds) {
        if (!Float.isFinite(seconds) || seconds < 0)
            throw new IllegalArgumentException("Seek time must be finite and non-negative");
        if (snapshot == null) return;
        double time = snapshot.loop() ? seconds : Math.min(seconds, snapshot.duration());
        snapshot = snapshot.at(time, snapshot.playing() && (snapshot.loop() || time < snapshot.duration()));
        notifyObservers();
    }

    /**
     * Changes the rate of an existing clock and discards the previous interpolation interval.
     * A zero rate freezes elapsed time without changing the playing flag.
     *
     * @param speed playback rate, where one is normal speed
     * @throws IllegalArgumentException if the rate is negative or not finite, even when idle
     */
    public synchronized void setSpeed(float speed) {
        if (!Float.isFinite(speed) || speed < 0)
            throw new IllegalArgumentException("Speed must be finite and non-negative");
        if (snapshot != null) snapshot = new Snapshot(snapshot.seconds(), snapshot.seconds(),
                snapshot.duration(), speed, snapshot.loop(), snapshot.playing());
        notifyObservers();
    }

    /**
     * Advances a host-driven clock. Negative and non-finite deltas are ignored.
     *
     * @param dt elapsed host time in seconds
     * @throws IllegalStateException if this is an owned timeline
     */
    public void tick(float dt) {
        if (owned) throw new IllegalStateException("A standalone player owns this timeline's ticks");
        advance(dt);
    }

    void tickOwned(float dt) { advance(dt); }

    /** Resource rebind changes the clip duration without replacing a clock followed by other targets. */
    synchronized void resizeOwned(float duration) {
        if (!owned) throw new IllegalStateException("Only the owning player may resize its clock");
        if (snapshot == null) return;
        var current = snapshot;
        double seconds = current.loop() ? current.seconds() : Math.min(current.seconds(), duration);
        double previous = current.loop() ? current.previous() : Math.min(current.previous(), duration);
        snapshot = new Snapshot(previous, seconds, duration, current.speed(), current.loop(),
                current.playing() && (current.loop() || seconds < duration));
        notifyObservers();
    }

    private synchronized void advance(float dt) {
        if (!Float.isFinite(dt) || dt < 0 || snapshot == null) return;
        var current = snapshot;
        if (!current.playing()) {
            // Retire the last interpolation interval after completion; later frames hold the endpoint.
            if (current.previous() != current.seconds()) snapshot = current.at(current.seconds(), false);
            notifyObservers();
            return;
        }
        double next = current.seconds() + (double) dt * current.speed();
        if (!current.loop()) next = Math.min(next, current.duration());
        snapshot = new Snapshot(current.seconds(), next, current.duration(), current.speed(), current.loop(),
                current.loop() || next < current.duration());
        notifyObservers();
    }

    private void notifyObservers() {
        Snapshot current = snapshot;
        for (ObserverRegistration registration : observers) {
            if (!registration.active().get()) {
                observers.remove(registration);
                continue;
            }
            try {
                registration.observer().accept(current);
            } catch (RuntimeException failure) {
                LOG.error("Animation timeline observer failed", failure);
            }
        }
    }

    private record ObserverRegistration(
            CopyOnWriteArrayList<ObserverRegistration> owner,
            Consumer<Snapshot> observer,
            AtomicBoolean active
    ) implements AutoCloseable {

        private ObserverRegistration {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(observer, "observer");
            Objects.requireNonNull(active, "active");
        }

        @Override
        public void close() {
            if (active.compareAndSet(true, false)) {
                owner.remove(this);
            }
        }
    }

    /**
     * Immutable endpoints and playback settings for one published clock state.
     *
     * @param previous elapsed seconds at the start of the interpolation interval
     * @param seconds elapsed seconds at the end of the interval
     * @param duration clip duration in seconds
     * @param speed elapsed seconds advanced per second of host time
     * @param loop whether the sampled time wraps at the clip duration
     * @param playing whether the clock remains active
     */
    public record Snapshot(double previous, double seconds, float duration, float speed, boolean loop, boolean playing) {
        private Snapshot at(double time, boolean playing) { return new Snapshot(time, time, duration, speed, loop, playing); }

        /**
         * Interpolates elapsed time before wrapping or clamping it to the clip, without advancing the clock.
         *
         * @param partialTick fraction of the interval, clamped to zero through one
         * @return clip-local seconds, or zero for a zero-duration clip
         * @throws IllegalArgumentException if the fraction is not finite
         */
        public float sampleTime(float partialTick) {
            if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("Partial tick must be finite");
            double elapsed = Math.fma(seconds - previous, Math.clamp(partialTick, 0, 1), previous);
            return duration == 0 ? 0 : (float) (loop ? elapsed % duration : Math.min(elapsed, duration));
        }
    }
}
