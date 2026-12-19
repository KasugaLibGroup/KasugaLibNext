package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Channel snapshot for animation sampling and blending.
 *
 * <p>The maps are unmodifiable snapshots. Keys, material references, and channel values
 * are retained. {@link Bone} copies its transform on creation, but exposes that mutable
 * copy through its accessor. Treat it as read-only when sharing a pose between consumers.
 *
 * @param morphs morph contributions keyed by morph identifier
 * @param bones transform contributions keyed by bone name or accepted alias
 * @param frames material frame selections keyed by material reference
 * @param ikEnabled switches keyed by effective IK chain ID
 * @param boneVisibility visibility overrides keyed by bone name or accepted alias
 */
public record Pose(
        Map<Object, Morph> morphs,
        Map<String, Bone> bones,
        Map<Object, Frame> frames,
        Map<String, Boolean> ikEnabled,
        Map<String, Boolean> boneVisibility
) {

    /**
     * One morph contribution. Ordinary contributions retain a separate value and factor;
     * linear weights bypass the ordinary bounded morph path.
     *
     * @param value morph value or linear weight
     * @param factor factor carried by an ordinary morph contribution
     * @param unbounded whether to treat the value as a linear displacement weight
     */
    public record Morph(float value, float factor, boolean unbounded) {
        /**
         * Creates an ordinary morph contribution.
         *
         * @param value morph channel value
         * @param factor weighting factor used by the bounded morph path
         */
        public Morph(float value, float factor) { this(value, factor, false); }
    }

    /**
     * One bone transform contribution and how it is applied to the model.
     *
     * @param transform local-space transform; the constructor copies it, the accessor does not
     * @param mode how the transform combines with skeleton state
     */
    public record Bone(Transform transform, ApplyMode mode) {
        /**
         * Copies the supplied transform so later mutations of the input do not change this contribution.
         *
         * @throws NullPointerException if the transform or apply mode is null
         */
        public Bone {
            Objects.requireNonNull(transform, "transform");
            Objects.requireNonNull(mode, "mode");
            transform = transform.copy();
        }
    }

    /**
     * Selects an animation frame for a material.
     *
     * @param materialRef material key interpreted by the receiving {@link MaterialResolver}
     * @param frame frame index; a negative value is ignored by {@link ModelInstancePoseSink}
     */
    public record Frame(Object materialRef, int frame) {
        /**
         * Retains the material reference without resolving it.
         *
         * @throws NullPointerException if the material reference is null
         */
        public Frame {
            Objects.requireNonNull(materialRef, "materialRef");
        }
    }

    /**
     * Creates a snapshot with no IK or bone-visibility commands.
     *
     * @param morphs morph channel map
     * @param bones bone transform map
     * @param frames material frame map
     */
    public Pose(Map<Object, Morph> morphs, Map<String, Bone> bones, Map<Object, Frame> frames) {
        this(morphs, bones, frames, Map.of());
    }

    /**
     * Creates a snapshot with no bone-visibility commands.
     *
     * @param morphs morph channel map
     * @param bones bone transform map
     * @param frames material frame map
     * @param ikEnabled effective IK chain switches
     */
    public Pose(Map<Object, Morph> morphs, Map<String, Bone> bones, Map<Object, Frame> frames,
                Map<String, Boolean> ikEnabled) {
        this(morphs, bones, frames, ikEnabled, Map.of());
    }

    /**
     * Copies the channel maps without cloning their values or preserving their iteration order.
     *
     * @throws NullPointerException if a map, key, or value is null
     */
    public Pose {
        morphs = Map.copyOf(morphs);
        bones = Map.copyOf(bones);
        frames = Map.copyOf(frames);
        ikEnabled = Map.copyOf(ikEnabled);
        boneVisibility = Map.copyOf(boneVisibility);
    }

    private static final Pose EMPTY = new Pose(Map.of(), Map.of(), Map.of());

    /**
     * Returns the shared no-channel snapshot.
     *
     * @return empty pose; applying it may still clear previously owned channels on a sink
     */
    public static Pose empty() {
        return EMPTY;
    }

    /**
     * Creates a snapshot with one ordinary morph contribution.
     *
     * @param id morph identifier
     * @param value morph channel value
     * @param factor weighting factor
     * @return one-channel pose
     */
    public static Pose morph(Object id, float value, float factor) {
        return new Builder().morph(id, value, factor).build();
    }

    /**
     * Creates one ordinary morph contribution with unit factor.
     *
     * @param id morph identifier
     * @param value morph channel value
     * @return one-channel pose
     */
    public static Pose morph(Object id, float value) {
        return morph(id, value, 1f);
    }

    /**
     * Creates a single bone transform contribution.
     *
     * @param name skeleton bone name or alias
     * @param transform local-space transform, copied on insertion
     * @param mode how the sink applies the transform
     * @return one-channel pose
     */
    public static Pose bone(String name, Transform transform, ApplyMode mode) {
        return new Builder().bone(name, transform, mode).build();
    }

    /**
     * Creates a replacement bone transform rather than an additive or multiplicative one.
     *
     * @param name skeleton bone name or alias
     * @param transform local-space transform, copied on insertion
     * @return one-channel pose
     */
    public static Pose bone(String name, Transform transform) {
        return bone(name, transform, ApplyMode.REPLACE);
    }

    /**
     * Creates a single material frame selection without resolving the material.
     *
     * @param materialRef reference understood by the receiving material resolver
     * @param frame frame index to request
     * @return one-channel pose
     */
    public static Pose frame(Object materialRef, int frame) {
        return new Builder().frame(materialRef, frame).build();
    }

    /**
     * Creates a single explicit bone visibility command.
     *
     * @param name skeleton bone name or alias
     * @param visible true to show or false to hide
     * @return one-channel pose
     */
    public static Pose boneVisible(String name, boolean visible) {
        return new Builder().boneVisible(name, visible).build();
    }

    /**
     * Checks all five channel maps, including IK and visibility switches.
     *
     * @return true if the pose contains no channels
     */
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

        /**
         * Replaces the ordinary contribution for a morph key.
         *
         * @param id morph identifier
         * @param value morph channel value
         * @param factor weighting factor
         * @return this builder
         */
        public Builder morph(Object id, float value, float factor) {
            morphs.put(id, new Morph(value, factor));
            return this;
        }

        /**
         * Replaces a morph contribution with a linear displacement weight.
         *
         * @param id morph identifier
         * @param weight finite weight; negative and greater-than-one values are allowed
         * @return this builder
         * @throws IllegalArgumentException if the weight is not finite
         */
        public Builder morphWeight(Object id, float weight) {
            if (!Float.isFinite(weight)) throw new IllegalArgumentException("Morph weight must be finite");
            morphs.put(id, new Morph(weight, 1f, true));
            return this;
        }

        /**
         * Stores the supplied contribution, retaining its bounded or linear mode.
         *
         * @param id morph identifier
         * @param value non-null contribution
         * @return this builder
         */
        public Builder morph(Object id, Morph value) {
            morphs.put(id, Objects.requireNonNull(value));
            return this;
        }

        /**
         * Replaces a bone contribution and makes a copy of the input transform.
         *
         * @param name bone name or alias
         * @param transform bone-local target
         * @param mode transform application mode
         * @return this builder
         */
        public Builder bone(String name, Transform transform, ApplyMode mode) {
            bones.put(name, new Bone(transform, mode));
            return this;
        }

        /**
         * Replaces the selected frame for a material reference.
         *
         * @param materialRef key understood by the receiving resolver
         * @param frame frame index to request
         * @return this builder
         */
        public Builder frame(Object materialRef, int frame) {
            frames.put(materialRef, new Frame(materialRef, frame));
            return this;
        }

        /**
         * Records an explicit enable or disable command for an IK chain.
         *
         * @param chain effective chain identifier, not a bone alias
         * @param enabled requested state
         * @return this builder
         */
        public Builder ikEnabled(String chain, boolean enabled) {
            ikEnabled.put(Objects.requireNonNull(chain, "chain"), enabled);
            return this;
        }

        /**
         * Records an explicit visibility override for a bone.
         *
         * @param name bone name or alias
         * @param visible true to show or false to hide
         * @return this builder
         */
        public Builder boneVisible(String name, boolean visible) {
            boneVisibility.put(Objects.requireNonNull(name, "bone"), visible);
            return this;
        }

        /**
         * Overlays another pose; its entries replace existing values with matching keys.
         * This does not interpolate or clone the incoming channel values.
         *
         * @param other pose to overlay, or null to leave the builder unchanged
         * @return this builder
         */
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

        /**
         * Checks whether any channel has been recorded.
         *
         * @return true if all channel maps are empty
         */
        public boolean isEmpty() {
            return morphs.isEmpty() && bones.isEmpty() && frames.isEmpty() && ikEnabled.isEmpty()
                    && boneVisibility.isEmpty();
        }

        /**
         * Takes a snapshot of the current maps without clearing this builder. Channel values
         * are shared with the builder until entries are replaced.
         *
         * @return pose with unmodifiable channel maps
         * @throws NullPointerException if a channel key or value is null
         */
        public Pose build() {
            return new Pose(morphs, bones, frames, ikEnabled, boneVisibility);
        }
    }
}
