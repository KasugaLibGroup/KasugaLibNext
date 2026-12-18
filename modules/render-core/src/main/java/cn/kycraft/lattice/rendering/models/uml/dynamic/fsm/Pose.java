package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A pose: morph weights, bone targets, material/sprite frame picks, IK switches and bone visibility. Immutable; {@link Bone} copies
 * its {@link Transform} on construction. Used both as a state's target pose and as a layer's cross-faded output.
 */
public record Pose(
        Map<Object, Morph> morphs,
        Map<String, Bone> bones,
        Map<Object, Frame> frames,
        Map<String, Boolean> ikEnabled,
        Map<String, Boolean> boneVisibility
) {

    public record Morph(float value, float factor, boolean unbounded) {
        public Morph(float value, float factor) { this(value, factor, false); }
    }

    public record Bone(Transform transform, ApplyMode mode) {
        public Bone {
            Objects.requireNonNull(transform, "transform");
            Objects.requireNonNull(mode, "mode");
            transform = transform.copy();
        }
    }

    public record Frame(Object materialRef, int frame) {
        public Frame {
            Objects.requireNonNull(materialRef, "materialRef");
        }
    }

    public Pose(Map<Object, Morph> morphs, Map<String, Bone> bones, Map<Object, Frame> frames) {
        this(morphs, bones, frames, Map.of());
    }

    public Pose(Map<Object, Morph> morphs, Map<String, Bone> bones, Map<Object, Frame> frames,
                Map<String, Boolean> ikEnabled) {
        this(morphs, bones, frames, ikEnabled, Map.of());
    }

    public Pose {
        morphs = Map.copyOf(morphs);
        bones = Map.copyOf(bones);
        frames = Map.copyOf(frames);
        ikEnabled = Map.copyOf(ikEnabled);
        boneVisibility = Map.copyOf(boneVisibility);
    }

    private static final Pose EMPTY = new Pose(Map.of(), Map.of(), Map.of());

    public static Pose empty() {
        return EMPTY;
    }

    public static Pose morph(Object id, float value, float factor) {
        return new Builder().morph(id, value, factor).build();
    }

    public static Pose morph(Object id, float value) {
        return morph(id, value, 1f);
    }

    public static Pose bone(String name, Transform transform, ApplyMode mode) {
        return new Builder().bone(name, transform, mode).build();
    }

    public static Pose bone(String name, Transform transform) {
        return bone(name, transform, ApplyMode.REPLACE);
    }

    public static Pose frame(Object materialRef, int frame) {
        return new Builder().frame(materialRef, frame).build();
    }

    public static Pose boneVisible(String name, boolean visible) {
        return new Builder().boneVisible(name, visible).build();
    }

    public boolean isEmpty() {
        return morphs.isEmpty() && bones.isEmpty() && frames.isEmpty() && ikEnabled.isEmpty()
                && boneVisibility.isEmpty();
    }

    /** Clip channels override static targets. Reuse immutable maps for disjoint channels. */
    Pose withOverrides(Pose clip) {
        if (clip == null || clip.isEmpty()) return this;
        if (isEmpty()) return clip;
        return new Pose(overlay(morphs, clip.morphs), overlay(bones, clip.bones),
                overlay(frames, clip.frames), overlay(ikEnabled, clip.ikEnabled),
                overlay(boneVisibility, clip.boneVisibility));
    }

    private static <K, V> Map<K, V> overlay(Map<K, V> base, Map<K, V> overrides) {
        if (base.isEmpty()) return overrides;
        if (overrides.isEmpty()) return base;
        Map<K, V> result = new LinkedHashMap<>(base);
        result.putAll(overrides);
        return result;
    }

    /**
     * Mutable accumulator for building a {@link Pose} — used by {@link State} (its target pose) and by
     * the runtime's cross-fade blending.
     */
    public static final class Builder {

        private final Map<Object, Morph> morphs = new LinkedHashMap<>();
        private final Map<String, Bone> bones = new LinkedHashMap<>();
        private final Map<Object, Frame> frames = new LinkedHashMap<>();
        private final Map<String, Boolean> ikEnabled = new LinkedHashMap<>();
        private final Map<String, Boolean> boneVisibility = new LinkedHashMap<>();

        public Builder morph(Object id, float value, float factor) {
            morphs.put(id, new Morph(value, factor));
            return this;
        }

        /** Linear displacement weight, including negative values and values above one (e.g. glTF). */
        public Builder morphWeight(Object id, float weight) {
            if (!Float.isFinite(weight)) throw new IllegalArgumentException("Morph weight must be finite");
            morphs.put(id, new Morph(weight, 1f, true));
            return this;
        }

        public Builder morph(Object id, Morph value) {
            morphs.put(id, Objects.requireNonNull(value));
            return this;
        }

        public Builder bone(String name, Transform transform, ApplyMode mode) {
            bones.put(name, new Bone(transform, mode));
            return this;
        }

        public Builder frame(Object materialRef, int frame) {
            frames.put(materialRef, new Frame(materialRef, frame));
            return this;
        }

        public Builder ikEnabled(String chain, boolean enabled) {
            ikEnabled.put(Objects.requireNonNull(chain, "chain"), enabled);
            return this;
        }

        public Builder boneVisible(String name, boolean visible) {
            boneVisibility.put(Objects.requireNonNull(name, "bone"), visible);
            return this;
        }

        public Builder merge(Pose other) {
            if (other == null) {
                return this;
            }
            morphs.putAll(other.morphs());
            bones.putAll(other.bones());
            frames.putAll(other.frames());
            ikEnabled.putAll(other.ikEnabled());
            boneVisibility.putAll(other.boneVisibility());
            return this;
        }

        public boolean isEmpty() {
            return morphs.isEmpty() && bones.isEmpty() && frames.isEmpty() && ikEnabled.isEmpty()
                    && boneVisibility.isEmpty();
        }

        public Pose build() {
            return new Pose(morphs, bones, frames, ikEnabled, boneVisibility);
        }
    }
}
