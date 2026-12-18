package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import cn.kycraft.lattice.formula.compute.data.Namespace;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Named sampler/data bindings shared by a model's instances. Register while loading, before playback. */
public final class AnimationLibrary {
    private final Map<String, Clip<?>> clips = new LinkedHashMap<>();

    /** A format adapter remains behind its sampler; the runtime only sees duration and Pose. */
    public record Clip<T>(String name, AnimationSampler<T> sampler, T data) {
        /**
         * Creates a sampler binding without copying the backing data.
         *
         * @param name clip name, or {@code null} for an unnamed binding
         * @param sampler non-null evaluator for the backing data
         * @param data non-null format-specific backing data
         */
        public Clip {
            Objects.requireNonNull(sampler, "sampler");
            Objects.requireNonNull(data, "data");
        }
        /**
         * Returns the duration in seconds as reported by this binding's sampler.
         */
        public float duration() { return sampler.duration(data); }
        /**
         * Samples the bound clip without advancing playback.
         *
         * @param seconds normalized clip-local time in seconds
         * @return the sampled pose
         */
        public Pose sample(float seconds) { return sampler.sample(data, seconds); }
        /**
         * Samples the bound clip through the sampler's namespace-aware overload.
         *
         * @param seconds normalized clip-local time in seconds
         * @param namespace optional formula namespace, interpreted by the sampler
         * @return the sampled pose
         */
        public Pose sample(float seconds, @Nullable Namespace namespace) { return sampler.sample(data, seconds, namespace); }
    }

    /**
     * Registers a binding, replacing any previous binding with the same name.
     *
     * @param <T> backing animation data type
     * @param name non-null, non-blank lookup key
     * @param sampler evaluator for the supplied data
     * @param data format-specific backing data
     * @return the newly registered binding
     * @throws IllegalArgumentException if the name is null or blank
     */
    public <T> Clip<T> register(String name, AnimationSampler<T> sampler, T data) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("empty animation name");
        Clip<T> clip = new Clip<>(name, sampler, data);
        clips.put(name, clip);
        return clip;
    }

    /**
     * Looks up a named binding.
     *
     * @param name exact registered name
     * @return the binding, or {@code null} if not registered
     */
    public Clip<?> get(String name) { return clips.get(name); }
    /**
     * Checks whether the exact name is registered.
     *
     * @param name exact registered name
     * @return whether the library has a binding for that name
     */
    public boolean contains(String name) { return clips.containsKey(name); }
    /**
     * Returns an unmodifiable live view of the named bindings in insertion order.
     */
    public Map<String, Clip<?>> clips() { return Collections.unmodifiableMap(clips); }

    /**
     * Adapts a bound clip to an ordinary sampler by forwarding duration and both sampling calls.
     */
    public static final AnimationSampler<Clip<?>> SAMPLER = new AnimationSampler<>() {
        @Override public float duration(Clip<?> clip) { return clip.duration(); }
        @Override public Pose sample(Clip<?> clip, float seconds) { return clip.sample(seconds); }
        @Override public Pose sample(Clip<?> clip, float seconds, @Nullable Namespace namespace) {
            return clip.sample(seconds, namespace);
        }
    };

    private static final AnimationSampler<Pose> STATIC_POSE = new AnimationSampler<>() {
        @Override public float duration(Pose pose) { return 0; }
        @Override public Pose sample(Pose pose, float seconds) { return pose; }
    };

    /** An unnamed constant clip reuses the same playback and channel-reset path as animations. */
    public static Clip<Pose> pose(Pose pose) { return new Clip<>(null, STATIC_POSE, pose); }
}
