package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.TransformDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.math.Easing;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationClip;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Data-driven animation clip: keyframes, formulas, morphs, material frames and named camera tracks and bone visibility.
 *
 * <p>JSON shape mirrors the FSM's {@code state_machines/*.json} conventions ({@link TransformDefinition}
 * for transforms, angles in degrees, easing referenced by canonical name — see {@link Easing#byName}):
 * <pre>{@code
 * {
 *   "id": "lattice:wheel_spin",
 *   "duration_seconds": 1.0,
 *   "bones": [
 *     { "bone": "wheel_r", "keyframes": [
 *       { "time": 0.0, "transform": { "rotate": [0, 0, 0] }, "easing": "linear" },
 *       { "time": 1.0, "transform": { "rotate": [0, 360, 0] }, "easing": "ease_in_out_cubic" }
 *     ]}
 *   ]
 * }
 * }</pre>
 *
 * <p>Formula variables are evaluated in declaration order before any formula transform. A formula
 * transform targets either an entire rigid model part or one bone inside a model instance. Both
 * target scopes share one expression namespace and one complete transform shape.
 *
 * @param id identifier used to reference this clip
 * @param durationSeconds clip duration in seconds
 * @param bones keyframe transform tracks keyed by bone name; retained without a defensive copy
 * @param morphs morph tracks; retained without a defensive copy
 * @param frames material-frame tracks; retained without a defensive copy
 * @param cameras named logical camera tracks; copied and checked for duplicate names
 * @param variables formula variables in evaluation order; copied and checked for duplicate names
 * @param formulaTransforms formula-driven transform tracks; copied and checked for duplicate targets
 * @param boneVisibility stepwise visibility tracks; copied and checked for duplicate bone names
 */
public record AnimationClip(
        Id id,
        float durationSeconds,
        List<BoneTrack> bones,
        List<MorphTrack> morphs,
        List<FrameTrack> frames,
        List<CameraTrack> cameras,
        List<FormulaVariable> variables,
        List<FormulaTransformTrack> formulaTransforms,
        List<VisibilityTrack> boneVisibility
) {

    /** Creates a clip with no cameras, variables, formula transforms or visibility tracks. */
    public AnimationClip(Id id, float durationSeconds, List<BoneTrack> bones, List<MorphTrack> morphs,
                         List<FrameTrack> frames) {
        this(id, durationSeconds, bones, morphs, frames, List.of(), List.of(), List.of(), List.of());
    }

    /** Creates a clip without variables, formula transforms or visibility tracks. */
    public AnimationClip(Id id, float durationSeconds, List<BoneTrack> bones, List<MorphTrack> morphs,
                         List<FrameTrack> frames, List<CameraTrack> cameras) {
        this(id, durationSeconds, bones, morphs, frames, cameras, List.of(), List.of(), List.of());
    }

    /**
     * Creates a clip with the supplied tracks and no bone visibility overrides.
     *
     * @param id clip identifier
     * @param durationSeconds clip duration in seconds
     * @param bones bone transform tracks
     * @param morphs morph value tracks
     * @param frames material-frame tracks
     * @param cameras named camera tracks
     * @param variables formula variables in evaluation order
     * @param formulaTransforms formula-driven rigid-part and bone tracks
     */
    public AnimationClip(Id id, float durationSeconds, List<BoneTrack> bones, List<MorphTrack> morphs,
                         List<FrameTrack> frames, List<CameraTrack> cameras, List<FormulaVariable> variables,
                         List<FormulaTransformTrack> formulaTransforms) {
        this(id, durationSeconds, bones, morphs, frames, cameras, variables, formulaTransforms, List.of());
    }

    /**
     * Constructs a clip and checks named targets. Pass stable lists for bone, morph and material
     * tracks if the clip will be shared as animation data.
     *
     * @throws IllegalArgumentException for duplicate camera, formula or visibility names or
     *         targets, or invalid camera track data
     * @throws NullPointerException if a copied list or one of its entries is null
     */
    public AnimationClip {
        cameras = List.copyOf(cameras);
        variables = List.copyOf(variables);
        formulaTransforms = List.copyOf(formulaTransforms);
        boneVisibility = List.copyOf(boneVisibility);
        var names = new HashSet<String>();
        for (VisibilityTrack track : boneVisibility) {
            if (!names.add(track.bone())) throw new IllegalArgumentException("Duplicate visibility target: " + track.bone());
        }
        names.clear();
        for (var camera : cameras) {
            if (!names.add(camera.camera())) throw new IllegalArgumentException("Duplicate camera target: " + camera.camera());
            new CameraAnimationClip(id, durationSeconds, camera.tracks());
        }
        names.clear();
        for (var variable : variables) {
            if (!names.add(variable.name())) {
                throw new IllegalArgumentException("Duplicate formula variable: " + variable.name());
            }
        }
        names.clear();
        for (var track : formulaTransforms) {
            if (!names.add(track.target().key())) {
                throw new IllegalArgumentException("Duplicate formula transform target: " + track.target());
            }
        }
    }

    /** Easing name {@code ↔} built-in instance; unknown names decode to {@link Easing#linear()}. */
    public static final Codec<Easing> EASING_CODEC = Easing.CODEC;

    private record Data(Id id, float durationSeconds, List<BoneTrack> bones, List<MorphTrack> morphs,
                        List<FrameTrack> frames, List<CameraTrack> cameras,
                        List<FormulaVariable> variables, List<FormulaTransformTrack> formulaTransforms,
                        List<VisibilityTrack> boneVisibility) {}

    /**
     * Data codec for animation clips. Omitted duration defaults to one second; omitted track
     * lists are empty. Constructor validation errors of type {@link IllegalArgumentException}
     * are reported as decode errors.
     */
    public static final Codec<AnimationClip> CODEC = RecordCodecBuilder.<Data>create(instance -> instance.group(
            Id.CODEC.fieldOf("id").forGetter(Data::id),
            Codec.FLOAT.optionalFieldOf("duration_seconds", 1f).forGetter(Data::durationSeconds),
            BoneTrack.CODEC.listOf().optionalFieldOf("bones", List.of()).forGetter(Data::bones),
            MorphTrack.CODEC.listOf().optionalFieldOf("morphs", List.of()).forGetter(Data::morphs),
            FrameTrack.CODEC.listOf().optionalFieldOf("frames", List.of()).forGetter(Data::frames),
            CameraTrack.CODEC.listOf().optionalFieldOf("cameras", List.of()).forGetter(Data::cameras),
            FormulaVariable.CODEC.listOf().optionalFieldOf("variables", List.of()).forGetter(Data::variables),
            FormulaTransformTrack.CODEC.listOf().optionalFieldOf("formula_transforms", List.of())
                    .forGetter(Data::formulaTransforms),
            VisibilityTrack.CODEC.listOf().optionalFieldOf("bone_visibility", List.of()).forGetter(Data::boneVisibility)
    ).apply(instance, Data::new)).comapFlatMap(data -> {
        try { return DataResult.success(new AnimationClip(data.id(), data.durationSeconds(), data.bones(),
                data.morphs(), data.frames(), data.cameras(), data.variables(),
                data.formulaTransforms(), data.boneVisibility())); }
        catch (IllegalArgumentException failure) { return DataResult.error(failure::getMessage); }
    }, clip -> new Data(clip.id(), clip.durationSeconds(), clip.bones(), clip.morphs(), clip.frames(),
            clip.cameras(), clip.variables(), clip.formulaTransforms(), clip.boneVisibility()));

    /**
     * Groups channel tracks for a logical camera target, independent of the output view ID.
     *
     * @param camera non-blank logical camera target name
     * @param tracks camera channel tracks copied in supplied order
     */
    public record CameraTrack(String camera, List<CameraAnimationClip.Track> tracks) {
        /**
         * Copies the channel list; clip-level timing validation occurs when the clip is built.
         *
         * @throws NullPointerException if the name, list, or a track is null
         * @throws IllegalArgumentException if the camera name is blank
         */
        public CameraTrack {
            Objects.requireNonNull(camera, "camera");
            if (camera.isBlank()) throw new IllegalArgumentException("Camera target must not be blank");
            tracks = List.copyOf(tracks);
        }

        /**
         * Codec requiring a camera name and a list of channel tracks.
         */
        public static final Codec<CameraTrack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.validate(name -> name.isBlank() ? DataResult.error(() -> "Camera target must not be blank")
                        : DataResult.success(name)).fieldOf("camera").forGetter(CameraTrack::camera),
                CameraAnimationClip.Track.CODEC.listOf().fieldOf("tracks").forGetter(CameraTrack::tracks)
        ).apply(instance, CameraTrack::new));
    }

    /**
     * One bone's transform track. Supply keys in increasing time order for sampling.
     *
     * @param bone target bone name
     * @param keyframes transform keys retained without a defensive copy
     */
    public record BoneTrack(String bone, List<Keyframe> keyframes) {

        /**
         * Codec requiring a bone name and transform keyframe list.
         */
        public static final Codec<BoneTrack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("bone").forGetter(BoneTrack::bone),
                Keyframe.CODEC.listOf().fieldOf("keyframes").forGetter(BoneTrack::keyframes)
        ).apply(instance, BoneTrack::new));
    }

    /**
     * One transform key. Its easing controls the outgoing segment to the next key.
     *
     * @param time clip-local time in seconds
     * @param transform local transform at this key
     * @param easing outgoing easing, with null normalized to linear
     */
    public record Keyframe(float time, TransformDefinition transform, Easing easing) {

        /**
         * Creates a key, replacing null easing with linear easing.
         */
        public Keyframe {
            easing = easing != null ? easing : Easing.linear();
        }

        /**
         * Codec requiring time and transform; omitted easing defaults to linear.
         */
        public static final Codec<Keyframe> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("time").forGetter(Keyframe::time),
                TransformDefinition.CODEC.fieldOf("transform").forGetter(Keyframe::transform),
                Easing.CODEC.optionalFieldOf("easing", Easing.linear()).forGetter(Keyframe::easing)
        ).apply(instance, Keyframe::new));
    }

    /**
     * A stepwise bone visibility track. Each key holds until the next key's time.
     *
     * @param bone non-blank target bone name
     * @param keyframes copied visibility keys, ordered by strictly increasing clip-local time
     */
    public record VisibilityTrack(String bone, List<VisibilityKeyframe> keyframes) {
        /**
         * Copies the keys and validates that their times are finite, non-negative and strictly increasing.
         *
         * @throws NullPointerException if the bone name, list, or a key is null
         * @throws IllegalArgumentException if the name is blank, the list is empty, or the times are invalid
         */
        public VisibilityTrack {
            if (Objects.requireNonNull(bone, "bone").isBlank()) {
                throw new IllegalArgumentException("Visibility track bone must not be blank");
            }
            keyframes = List.copyOf(keyframes);
            if (keyframes.isEmpty()) throw new IllegalArgumentException("Visibility track requires keyframes");
            float previousTime = -1f;
            for (VisibilityKeyframe keyframe : keyframes) {
                if (!Float.isFinite(keyframe.time()) || keyframe.time() < 0f || keyframe.time() <= previousTime) {
                    throw new IllegalArgumentException("Visibility keyframe times must be finite, nonnegative and increasing");
                }
                previousTime = keyframe.time();
            }
        }

        /**
         * Codec requiring a bone name and visibility keys; invalid tracks become decode errors.
         */
        public static final Codec<VisibilityTrack> CODEC = RecordCodecBuilder.<VisibilityTrackData>create(instance ->
                instance.group(
                        Codec.STRING.fieldOf("bone").forGetter(VisibilityTrackData::bone),
                        VisibilityKeyframe.CODEC.listOf().fieldOf("keyframes").forGetter(VisibilityTrackData::keyframes)
                ).apply(instance, VisibilityTrackData::new)).comapFlatMap(data -> {
            try {
                return DataResult.success(new VisibilityTrack(data.bone(), data.keyframes()));
            } catch (IllegalArgumentException failure) {
                return DataResult.error(failure::getMessage);
            }
        }, track -> new VisibilityTrackData(track.bone(), track.keyframes()));

        private record VisibilityTrackData(String bone, List<VisibilityKeyframe> keyframes) {}
    }

    /**
     * One discrete visibility state. Time validation belongs to the visibility track.
     *
     * @param time clip-local time in seconds
     * @param visible whether the target bone is visible
     */
    public record VisibilityKeyframe(float time, boolean visible) {
        /**
         * Codec requiring a time and a Boolean visibility value.
         */
        public static final Codec<VisibilityKeyframe> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("time").forGetter(VisibilityKeyframe::time),
                Codec.BOOL.fieldOf("visible").forGetter(VisibilityKeyframe::visible)
        ).apply(instance, VisibilityKeyframe::new));
    }

    /**
     * One morph track. Between keys, interpolation is linear in the eased fraction.
     *
     * @param morph target morph name
     * @param keyframes morph keys in sampling order, retained without a defensive copy
     */
    public record MorphTrack(String morph, List<MorphKeyframe> keyframes) {

        /**
         * Codec requiring a morph name and morph keyframe list.
         */
        public static final Codec<MorphTrack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("morph").forGetter(MorphTrack::morph),
                MorphKeyframe.CODEC.listOf().fieldOf("keyframes").forGetter(MorphTrack::keyframes)
        ).apply(instance, MorphTrack::new));
    }

    /**
     * One scalar morph key with easing for its outgoing segment.
     *
     * @param time clip-local time in seconds
     * @param value morph value at this key
     * @param easing outgoing easing, with null normalized to linear
     */
    public record MorphKeyframe(float time, float value, Easing easing) {

        /**
         * Creates a key, replacing null easing with linear easing.
         */
        public MorphKeyframe {
            easing = easing != null ? easing : Easing.linear();
        }

        /**
         * Codec requiring time and value; omitted easing defaults to linear.
         */
        public static final Codec<MorphKeyframe> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("time").forGetter(MorphKeyframe::time),
                Codec.FLOAT.fieldOf("value").forGetter(MorphKeyframe::value),
                Easing.CODEC.optionalFieldOf("easing", Easing.linear()).forGetter(MorphKeyframe::easing)
        ).apply(instance, MorphKeyframe::new));
    }

    /**
     * One material's discrete sprite-frame track. Sampling switches to the later frame at the midpoint between keys.
     *
     * @param material target material name
     * @param keyframes frame keys in sampling order, retained without a defensive copy
     */
    public record FrameTrack(String material, List<FrameKeyframe> keyframes) {

        /**
         * Codec requiring a material name and frame keyframe list.
         */
        public static final Codec<FrameTrack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("material").forGetter(FrameTrack::material),
                FrameKeyframe.CODEC.listOf().fieldOf("keyframes").forGetter(FrameTrack::keyframes)
        ).apply(instance, FrameTrack::new));
    }

    /**
     * One discrete material sprite frame.
     *
     * @param time clip-local time in seconds
     * @param frame sprite frame index
     */
    public record FrameKeyframe(float time, int frame) {

        /**
         * Codec requiring a time and an integer frame index.
         */
        public static final Codec<FrameKeyframe> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("time").forGetter(FrameKeyframe::time),
                Codec.INT.fieldOf("frame").forGetter(FrameKeyframe::frame)
        ).apply(instance, FrameKeyframe::new));
    }

    /**
     * One reusable formula value evaluated before formula tracks.
     *
     * <p>Expressions may read {@code query.*} values and variables declared earlier in the list.
     * The evaluated value is assigned to {@code name} in the clip namespace.
     *
     * @param name       formula variable name, for example {@code qj.angle}
     * @param expression arithmetic expression evaluated for each logical step
     */
    public record FormulaVariable(String name, String expression) {

        /** Validates that both fields are present. */
        public FormulaVariable {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Formula variable name must not be blank");
            }
            if (!name.matches(
                    "[a-z][a-z1-9]*(?:_[a-z1-9]+)*(?:\\.[a-z][a-z1-9]*(?:_[a-z1-9]+)*)*"
            )) {
                throw new IllegalArgumentException("Invalid formula variable name: " + name);
            }
            if (name.startsWith("query.")) {
                throw new IllegalArgumentException(
                        "Formula variable must not replace a query input: " + name
                );
            }
            if (expression == null || expression.isBlank()) {
                throw new IllegalArgumentException("Formula variable expression must not be blank: " + name);
            }
        }

        /** JSON codec for one formula variable. */
        public static final Codec<FormulaVariable> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(FormulaVariable::name),
                Codec.STRING.fieldOf("expression").forGetter(FormulaVariable::expression)
        ).apply(instance, FormulaVariable::new));
    }

    /**
     * Optional per-axis expressions. Blank axes use the identity for the containing channel.
     *
     * @param x X-axis expression, or blank to use the channel identity
     * @param y Y-axis expression, or blank to use the channel identity
     * @param z Z-axis expression, or blank to use the channel identity
     */
    public record FormulaVector(String x, String y, String z) {

        /** An all-axis identity expression vector. */
        public static final FormulaVector EMPTY = new FormulaVector("", "", "");

        /** Normalizes missing fields to blank expressions. */
        public FormulaVector {
            x = x == null ? "" : x;
            y = y == null ? "" : y;
            z = z == null ? "" : z;
        }

        /** JSON codec for one optional three-axis formula vector. */
        public static final Codec<FormulaVector> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("x", "").forGetter(FormulaVector::x),
                Codec.STRING.optionalFieldOf("y", "").forGetter(FormulaVector::y),
                Codec.STRING.optionalFieldOf("z", "").forGetter(FormulaVector::z)
        ).apply(instance, FormulaVector::new));
    }

    /**
     * Formula transform target.
     *
     * <p>A target with only {@code part} drives the entire rigid model part. A target with
     * {@code bone} drives that bone inside the selected part instance. Omitting {@code part} while
     * setting {@code bone} addresses a bone in the clip's single model instance.
     *
     * @param part optional model part or instance ID
     * @param bone optional bone ID inside that instance
     */
    public record FormulaTarget(@Nullable String part, @Nullable String bone) {

        /** Normalizes blank fields and requires at least one target component. */
        public FormulaTarget {
            part = blankToNull(part);
            bone = blankToNull(bone);
            if (part == null && bone == null) {
                throw new IllegalArgumentException(
                        "Formula target must declare part, bone, or both"
                );
            }
        }

        /** Whether this target addresses an entire rigid part. */
        public boolean isPartRoot() {
            return part != null && bone == null;
        }

        /** Whether this target addresses a bone. */
        public boolean isBone() {
            return bone != null;
        }

        private String key() {
            return (part == null ? "" : part) + '\u0000' + (bone == null ? "" : bone);
        }

        /** JSON codec for a formula transform target. */
        public static final Codec<FormulaTarget> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("part", "").forGetter(target ->
                        target.part() == null ? "" : target.part()),
                Codec.STRING.optionalFieldOf("bone", "").forGetter(target ->
                        target.bone() == null ? "" : target.bone())
        ).apply(instance, FormulaTarget::new));
    }

    /**
     * Complete formula transform.
     *
     * <p>Values are composed as translation, intrinsic Z-Y-X rotation in degrees, then scale.
     * Blank axes use identity values: zero for translation and rotation, one for scale.
     *
     * @param translate optional translation expressions
     * @param rotate    optional rotation expressions in degrees
     * @param scale     optional scale expressions
     */
    public record FormulaTransform(
            FormulaVector translate,
            FormulaVector rotate,
            FormulaVector scale
    ) {

        /** An identity formula transform. */
        public static final FormulaTransform EMPTY = new FormulaTransform(
                FormulaVector.EMPTY,
                FormulaVector.EMPTY,
                FormulaVector.EMPTY
        );

        /** Normalizes omitted transform vectors. */
        public FormulaTransform {
            translate = translate == null ? FormulaVector.EMPTY : translate;
            rotate = rotate == null ? FormulaVector.EMPTY : rotate;
            scale = scale == null ? FormulaVector.EMPTY : scale;
        }

        /** JSON codec for one complete formula transform. */
        public static final Codec<FormulaTransform> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                FormulaVector.CODEC.optionalFieldOf("translate", FormulaVector.EMPTY)
                        .forGetter(FormulaTransform::translate),
                FormulaVector.CODEC.optionalFieldOf("rotate", FormulaVector.EMPTY)
                        .forGetter(FormulaTransform::rotate),
                FormulaVector.CODEC.optionalFieldOf("scale", FormulaVector.EMPTY)
                        .forGetter(FormulaTransform::scale)
        ).apply(instance, FormulaTransform::new));
    }

    /**
     * One formula-driven transform for a rigid part or bone target.
     *
     * @param target    rigid part or bone target
     * @param transform complete local transform expressions
     */
    public record FormulaTransformTrack(FormulaTarget target, FormulaTransform transform) {

        /** Validates and normalizes one unified formula track. */
        public FormulaTransformTrack {
            target = Objects.requireNonNull(target, "target");
            transform = transform == null ? FormulaTransform.EMPTY : transform;
        }

        /** Creates a whole-part transform track. */
        public static FormulaTransformTrack part(String part, FormulaTransform transform) {
            return new FormulaTransformTrack(new FormulaTarget(part, null), transform);
        }

        /** Creates a bone transform track for a single model instance. */
        public static FormulaTransformTrack bone(String bone, FormulaTransform transform) {
            return new FormulaTransformTrack(new FormulaTarget(null, bone), transform);
        }

        /** Creates a bone transform track scoped to one model part instance. */
        public static FormulaTransformTrack bone(
                String part,
                String bone,
                FormulaTransform transform
        ) {
            return new FormulaTransformTrack(new FormulaTarget(part, bone), transform);
        }

        /** JSON codec for one unified formula transform track. */
        public static final Codec<FormulaTransformTrack> CODEC =
                RecordCodecBuilder.create(instance -> instance.group(
                        FormulaTarget.CODEC.fieldOf("target").forGetter(FormulaTransformTrack::target),
                        FormulaTransform.CODEC.optionalFieldOf("transform", FormulaTransform.EMPTY)
                                .forGetter(FormulaTransformTrack::transform)
                ).apply(instance, FormulaTransformTrack::new));
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
