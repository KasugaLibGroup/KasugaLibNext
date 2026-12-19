package cn.kycraft.lattice.rendering.output.camera;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationClip;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.math.Easing;
import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Independent world-position, Euler-angle and optical-zoom tracks.
 *
 * @param id clip identifier
 * @param durationSeconds declared duration in seconds
 * @param tracks immutable list of independent channels
 */
public record CameraAnimationClip(Id id, float durationSeconds, List<Track> tracks) {
    /**
     * Creates a clip, copying the track list and validating the duration and track bounds.
     *
     * @param id non-null clip identifier
     * @param durationSeconds finite, non-negative duration in seconds
     * @param tracks distinct channels whose last keyframe is at or before the duration
     * @throws IllegalArgumentException if duration is invalid, channels repeat, or a keyframe exceeds the duration
     */
    public CameraAnimationClip {
        Objects.requireNonNull(id, "id");
        if (!Float.isFinite(durationSeconds) || durationSeconds < 0)
            throw new IllegalArgumentException("Duration must be finite and non-negative");
        tracks = List.copyOf(tracks);
        var channels = EnumSet.noneOf(Channel.class);
        for (var track : tracks) {
            if (!channels.add(track.channel()))
                throw new IllegalArgumentException("Duplicate camera channel: " + track.channel());
            if (track.keyframes().getLast().time() > durationSeconds)
                throw new IllegalArgumentException("Keyframe exceeds clip duration");
        }
    }

    /**
     * Absolute camera pose components and a relative optical zoom channel.
     */
    public enum Channel {
        /** World x position in blocks. */
        X,
        /** World y position in blocks. */
        Y,
        /** World z position in blocks. */
        Z,
        /** Minecraft yaw angle in degrees. */
        YAW,
        /** Minecraft pitch angle in degrees. */
        PITCH,
        /** Minecraft roll angle in degrees. */
        ROLL,
        /** Positive optical magnification relative to the base field of view. */
        ZOOM;

        /**
         * Decodes channel names case-insensitively and encodes them in lowercase.
         */
        public static final Codec<Channel> CODEC = Codec.STRING.comapFlatMap(name -> {
            try { return DataResult.success(valueOf(name.toUpperCase(Locale.ROOT))); }
            catch (IllegalArgumentException failure) { return DataResult.error(() -> "Unknown camera channel: " + name); }
        }, channel -> channel.name().toLowerCase(Locale.ROOT));
    }

    /**
     * One keyframe on a scalar camera track.
     *
     * @param time clip time in seconds
     * @param value value in the owning channel's units
     * @param easing curve for the segment from this keyframe to the next
     */
    public record Keyframe(float time, double value, Easing easing) {
        /**
         * Creates a finite keyframe, defaulting to linear easing if no curve is supplied.
         *
         * @param time finite, non-negative clip time in seconds
         * @param value finite channel value
         * @param easing outgoing easing curve, or {@code null} for linear
         * @throws IllegalArgumentException if time is negative or either numeric value is not finite
         */
        public Keyframe {
            if (!Float.isFinite(time) || time < 0 || !Double.isFinite(value))
                throw new IllegalArgumentException("Keyframe time/value must be finite; time must be non-negative");
            easing = easing == null ? Easing.linear() : easing;
        }

        /**
         * Codec for time, value and optional outgoing easing; omitted easing is linear.
         */
        public static final Codec<Keyframe> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.validate(value -> Float.isFinite(value) && value >= 0
                        ? DataResult.success(value) : DataResult.error(() -> "Invalid keyframe time"))
                        .fieldOf("time").forGetter(Keyframe::time),
                Codec.DOUBLE.validate(value -> Double.isFinite(value)
                        ? DataResult.success(value) : DataResult.error(() -> "Invalid keyframe value"))
                        .fieldOf("value").forGetter(Keyframe::value),
                Easing.CODEC.optionalFieldOf("easing", Easing.linear()).forGetter(Keyframe::easing)
        ).apply(instance, Keyframe::new));
    }

    /**
     * One scalar channel with keyframes ordered by time.
     *
     * @param channel camera property being animated
     * @param keyframes immutable, time-sorted keys
     */
    public record Track(Channel channel, List<Keyframe> keyframes) {
        /**
         * Sorts the supplied keys by time and validates their values for this channel.
         *
         * @param channel non-null camera property
         * @param keyframes non-empty list with unique keyframe times
         * @throws IllegalArgumentException if keys are empty, times repeat, zoom is non-positive,
         *         or an angle does not fit in a finite float
         */
        public Track {
            Objects.requireNonNull(channel, "channel");
            keyframes = keyframes.stream().sorted(Comparator.comparingDouble(Keyframe::time)).toList();
            if (keyframes.isEmpty()) throw new IllegalArgumentException("Camera track needs keyframes");
            float previous = -1;
            for (var keyframe : keyframes) {
                if (keyframe.time() == previous) throw new IllegalArgumentException("Duplicate keyframe time");
                if (channel == Channel.ZOOM && keyframe.value() <= 0)
                    throw new IllegalArgumentException("Zoom keyframes must be positive");
                if ((channel == Channel.YAW || channel == Channel.PITCH || channel == Channel.ROLL)
                        && !Float.isFinite((float) keyframe.value()))
                    throw new IllegalArgumentException("Camera angles must fit a finite float");
                previous = keyframe.time();
            }
        }

        /**
         * Holds the first or last value outside the keyed interval. Inside it, interpolates using
         * the earlier keyframe's outgoing easing; interpolated zoom is floored at {@code 1e-6}.
         *
         * @param time finite clip time in seconds
         * @return the sampled scalar channel value
         * @throws IllegalArgumentException if the time is not finite
         */
        public double sample(float time) {
            if (!Float.isFinite(time)) throw new IllegalArgumentException("Sample time must be finite");
            if (time <= keyframes.getFirst().time()) return keyframes.getFirst().value();
            if (time >= keyframes.getLast().time()) return keyframes.getLast().value();
            int low = 0, high = keyframes.size() - 1;
            while (high - low > 1) {
                int middle = (low + high) >>> 1;
                if (keyframes.get(middle).time() <= time) low = middle;
                else high = middle;
            }
            var from = keyframes.get(low);
            var to = keyframes.get(high);
            float progress = (time - from.time()) / (to.time() - from.time());
            double value = Math.fma(to.value() - from.value(), from.easing().apply(progress), from.value());
            // Back/elastic easing can overshoot past zero; optical zoom must remain positive.
            return channel == Channel.ZOOM ? Math.max(1e-6, value) : value;
        }

        private record Data(Channel channel, List<Keyframe> keyframes) {}
        /**
         * Codec for one channel and its keyframe list, with track validation on decode.
         */
        public static final Codec<Track> CODEC = RecordCodecBuilder.<Data>create(instance -> instance.group(
                Channel.CODEC.fieldOf("channel").forGetter(Data::channel),
                Keyframe.CODEC.listOf().fieldOf("keyframes").forGetter(Data::keyframes)
        ).apply(instance, Data::new)).comapFlatMap(data -> {
            try { return DataResult.success(new Track(data.channel(), data.keyframes())); }
            catch (IllegalArgumentException failure) { return DataResult.error(failure::getMessage); }
        }, track -> new Data(track.channel(), track.keyframes()));
    }

    /**
     * Samples without advancing playback. Missing channels keep the base values; zoom is
     * relative to the supplied base field of view and is not accumulated by the clip.
     *
     * @param base non-null world camera view supplying missing channels and output dimensions
     * @param time finite, non-negative clip time in seconds; values beyond the duration are clamped
     * @return the sampled world camera view
     * @throws IllegalArgumentException if the time or resulting pose is invalid
     */
    public WorldCameraView sample(WorldCameraView base, float time) {
        Objects.requireNonNull(base, "base");
        return CameraClipSampler.INSTANCE.sample(this, time).apply(base);
    }

    /**
     * Extracts a named camera binding from a model animation clip, keeping its ID and duration.
     *
     * @param clip source animation clip
     * @param camera exact logical camera binding name
     * @return a camera clip with that binding's channels
     * @throws IllegalArgumentException if the named binding is not present
     */
    public static CameraAnimationClip from(AnimationClip clip, String camera) {
        for (var track : clip.cameras())
            if (track.camera().equals(camera)) return new CameraAnimationClip(clip.id(), clip.durationSeconds(), track.tracks());
        throw new IllegalArgumentException("No camera track '" + camera + "' in clip " + clip.id());
    }

    private record Data(Id id, float duration, List<Track> tracks) {}
    /**
     * Codec for the clip ID, duration in seconds and optional list of tracks, empty by default.
     */
    public static final Codec<CameraAnimationClip> CODEC = RecordCodecBuilder.<Data>create(instance -> instance.group(
            Id.CODEC.fieldOf("id").forGetter(Data::id),
            Codec.FLOAT.fieldOf("duration_seconds").forGetter(Data::duration),
            Track.CODEC.listOf().optionalFieldOf("tracks", List.of()).forGetter(Data::tracks)
    ).apply(instance, Data::new)).comapFlatMap(data -> {
        try { return DataResult.success(new CameraAnimationClip(data.id(), data.duration(), data.tracks())); }
        catch (IllegalArgumentException failure) { return DataResult.error(failure::getMessage); }
    }, clip -> new Data(clip.id(), clip.durationSeconds(), clip.tracks()));

    /**
     * Creates a builder for adding keys by channel.
     *
     * @param id clip identifier
     * @param durationSeconds declared clip duration in seconds
     * @return a new builder; clip and track bounds are checked on build
     */
    public static Builder builder(Id id, float durationSeconds) { return new Builder(id, durationSeconds); }

    /**
     * Collects camera keys by channel. Final track and duration validation happens on build.
     */
    public static final class Builder {
        private final Id id;
        private final float duration;
        private final EnumMap<Channel, List<Keyframe>> channels = new EnumMap<>(Channel.class);

        private Builder(Id id, float duration) { this.id = id; this.duration = duration; }

        /**
         * Adds one scalar keyframe.
         *
         * @param channel channel to animate
         * @param time clip time in seconds
         * @param value value in the channel's units
         * @param easing outgoing easing, or {@code null} for linear
         * @return this builder
         */
        public Builder keyframe(Channel channel, float time, double value, Easing easing) {
            channels.computeIfAbsent(Objects.requireNonNull(channel), ignored -> new ArrayList<>())
                    .add(new Keyframe(time, value, easing));
            return this;
        }

        /**
         * Adds simultaneous absolute world-position keys for all three axes.
         *
         * @param time clip time in seconds
         * @param x world x position in blocks
         * @param y world y position in blocks
         * @param z world z position in blocks
         * @param easing outgoing easing for each axis, or {@code null} for linear
         * @return this builder
         */
        public Builder move(float time, double x, double y, double z, Easing easing) {
            keyframe(Channel.X, time, x, easing);
            keyframe(Channel.Y, time, y, easing);
            return keyframe(Channel.Z, time, z, easing);
        }

        /**
         * Adds simultaneous absolute Minecraft Euler angles.
         *
         * @param time clip time in seconds
         * @param yaw yaw in degrees
         * @param pitch pitch in degrees
         * @param roll roll in degrees
         * @param easing outgoing easing for each angle, or {@code null} for linear
         * @return this builder
         */
        public Builder rotate(float time, float yaw, float pitch, float roll, Easing easing) {
            keyframe(Channel.YAW, time, yaw, easing);
            keyframe(Channel.PITCH, time, pitch, easing);
            return keyframe(Channel.ROLL, time, roll, easing);
        }

        /**
         * Adds an optical magnification key without changing camera position.
         *
         * @param time clip time in seconds
         * @param factor positive magnification relative to the base view
         * @param easing outgoing easing, or {@code null} for linear
         * @return this builder
         */
        public Builder zoom(float time, double factor, Easing easing) {
            return keyframe(Channel.ZOOM, time, factor, easing);
        }

        /**
         * Builds and validates independent sorted tracks and copies them into a new clip.
         *
         * @return the validated camera clip
         * @throws IllegalArgumentException if a track or clip fails validation
         */
        public CameraAnimationClip build() {
            return new CameraAnimationClip(id, duration, channels.entrySet().stream()
                    .map(entry -> new Track(entry.getKey(), entry.getValue())).toList());
        }
    }
}
