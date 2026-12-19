package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.FormulaTransformSampler;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateMachine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.ParameterSpec;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * One independently placed (and optionally animated) rigid model under a single {@link ProxyInstance}.
 *
 * <p>Content that needs several geometries for one element — a bogey frame plus its wheelsets, a
 * machine's body plus its rotating parts — lists them here instead of baking them into one model.
 * Each part gets its own {@code ModelInstance} in the pipeline, so parts can be transformed and
 * released independently; the proxy root stays the single authority for where the whole model group
 * sits.
 *
 * <h2>Placement</h2>
 * <p>{@link #local()} is the part's fixed pose <b>relative to the proxy root</b>, composed as
 * {@code root × local}. Both transforms are in the pipeline's root space (for block hosts that is
 * the block centre, see {@code BogeyRoots}); local values are usually copied from the reference
 * renderer of the same model. The part keeps its own snapshot, and {@link #local()} returns another
 * snapshot so content cannot mutate an assembled model's layout through the same Transform.
 *
 * <h2>Motion</h2>
 * <p>A part with a {@link Motion} is composed as {@code root × local × motion}. Tick motion is
 * published once per client tick and interpolated at render time; frame motion is captured once per
 * host frame and reused by render samples. {@link Spin} is retained as the common single-axis
 * motion; a complete local {@link Transform} can be supplied for translation, three-axis rotation,
 * and scale. Parts without motion are still driven at frame rate so their base pose follows a
 * moving host.
 * A spin angle comes either from the proxy's state machine ({@link Spin.Param}), a tick-native host
 * function ({@link Spin.TickSource}), or a frame-native host function ({@link Spin.FrameSource}).
 * The sampler performs interpolation only for tick-domain motion.
 *
 * @param model     the model resource; routed by file extension like any other model
 * @param modelName the model name inside the file (MMD {@code .pmx} only), otherwise {@code null}
 * @param local     fixed pose relative to the proxy root; an identity transform centres the part on
 *                  the root
 * @param motion    optional local motion, or {@code null} for a part that only follows its host
 */
public record ModelPart(
        ResourceLocation model,
        @Nullable String modelName,
        Transform local,
        @Nullable Motion motion
) {

    /**
     * Copies the fixed placement so later edits to the supplied transform do not move the part.
     *
     * @throws NullPointerException if the model resource or transform is null
     */
    public ModelPart {
        Objects.requireNonNull(model, "model");
        local = Objects.requireNonNull(local, "local").copy();
    }

    /**
     * Returns an independent copy of the fixed part placement.
     *
     * @return mutable transform relative to the proxy root
     */
    @Override
    public Transform local() {
        return local.copy();
    }

    /**
     * Samples the fixed pose and reads frame-domain motion directly for an immediate draw.
     * Tick motion is not read by this path; that requires published tick history.
     *
     * @param partialTick finite render fraction; no further interpolation is applied to frame motion
     * @return new local transform, with valid frame-domain motion composed after the fixed placement
     * @throws IllegalArgumentException if the render fraction is non-finite
     */
    public Transform sampleFramePose(float partialTick) {
        Transform pose = local();
        Transform frame = PartMotionSampler.captureFrame(motion).sample(partialTick);
        if (frame != null) pose.mul(frame);
        return pose;
    }

    /** A static part centred on the proxy root. */
    public static ModelPart of(ResourceLocation model) {
        return new ModelPart(model, null, new Transform(), null);
    }

    /** A static part at {@code local} relative to the proxy root. */
    public static ModelPart at(ResourceLocation model, Transform local) {
        return new ModelPart(model, null, local, null);
    }

    /** The same part, now spinning; keeps model, name and local placement. */
    public ModelPart spinning(Spin spin) {
        return moving(Objects.requireNonNull(spin, "spin"));
    }

    /**
     * The same part with a complete local motion; keeps model and local placement.
     *
     * <p>The motion is applied after {@link #local()}, so its translation/rotation/scale uses the
     * part's own origin. This is the general path for mechanisms that need more than single-axis
     * rotation.
     */
    public ModelPart moving(Motion motion) {
        return new ModelPart(model, modelName, this.local, Objects.requireNonNull(motion, "motion"));
    }

    /** The part's current motion in its pre-generalized {@link Spin} form, if it is one. */
    public @Nullable Spin spin() {
        return motion instanceof Spin spin ? spin : null;
    }

    /** The clock domain in which one part motion is authored. */
    public enum TimeDomain {
        /**
         * Motion sampled at logical ticks and interpolated when rendered.
         */
        TICK,
        /**
         * Motion supplied at the host frame rate, without additional interpolation.
         */
        FRAME
    }

    /** A local motion whose explicit time domain determines when and how it is sampled. */
    public sealed interface Motion permits TransformMotion, Spin {

        /**
         * Time domain of this motion.
         */
        TimeDomain timeDomain();
    }

    /** A complete local Transform authored in either a game tick or a host frame domain. */
    public sealed interface TransformMotion extends Motion
            permits TransformMotion.Tick, TransformMotion.Frame {

        /** Produces one game tick's complete local motion. */
        @FunctionalInterface
        interface TickSource {
            /**
             * Reads the complete transform for this logical tick.
             *
             * @param machine optional associated state machine
             * @return local motion, or null for no valid motion
             */
            @Nullable Transform atTick(@Nullable StateMachine<?> machine);
        }

        /** Reads the host's already frame-interpolated complete local motion. */
        @FunctionalInterface
        interface FrameSource {
            /**
             * Reads the complete already-interpolated host-frame transform.
             *
             * @return local motion, or null for no valid motion
             */
            @Nullable Transform current();
        }

        /**
         * Tick-domain complete motion, interpolated from logical snapshots.
         *
         * @param source producer of the tick transform
         */
        record Tick(TickSource source) implements TransformMotion {

            /**
             * Creates the motion binding without reading the source.
             *
             * @throws NullPointerException if the source is null
             */
            public Tick {
                Objects.requireNonNull(source, "source");
            }

            /**
             * @return {@link TimeDomain#TICK}
             */
            @Override
            public TimeDomain timeDomain() {
                return TimeDomain.TICK;
            }
        }

        /**
         * Frame-domain complete motion in host-interpolated space.
         *
         * @param source producer of the frame transform
         */
        record Frame(FrameSource source) implements TransformMotion {

            /**
             * Creates the motion binding without reading the source.
             *
             * @throws NullPointerException if the source is null
             */
            public Frame {
                Objects.requireNonNull(source, "source");
            }

            /**
             * @return {@link TimeDomain#FRAME}
             */
            @Override
            public TimeDomain timeDomain() {
                return TimeDomain.FRAME;
            }
        }
    }

    /** Defines complete motion sampled once per game tick. */
    public static TransformMotion tickTransform(TransformMotion.TickSource source) {
        return new TransformMotion.Tick(source);
    }

    /**
     * Creates a tick-domain motion from one part in a compiled formula animation clip.
     *
     * <p>The input callback assigns current {@code query.*} values before sampling. The sampler
     * caches unchanged inputs, so several parts may share one sampler and input source within the
     * same logical step.
     *
     * @param sampler formula part sampler shared by the model group
     * @param part    target part ID declared by the clip
     * @param input   assigns current formula inputs
     * @return complete tick-domain local motion
     */
    public static TransformMotion tickFormula(
            FormulaTransformSampler sampler,
            String part,
            Consumer<FormulaTransformSampler> input
    ) {
        Objects.requireNonNull(sampler, "sampler");
        if (part == null || part.isBlank()) {
            throw new IllegalArgumentException("Formula part ID must not be blank");
        }
        Objects.requireNonNull(input, "input");
        if (!sampler.parts().contains(part)) {
            throw new IllegalArgumentException("Unknown formula part: " + part);
        }
        return tickTransform(ignored -> {
            input.accept(sampler);
            return sampler.samplePart(part);
        });
    }

    /** Defines complete motion sampled from the host's current render frame. */
    public static TransformMotion frameTransform(TransformMotion.FrameSource source) {
        return new TransformMotion.Frame(source);
    }

    /**
     * Creates a frame-domain motion from one part in a compiled formula animation clip.
     *
     * <p>The input callback assigns current {@code query.*} values before sampling. This is
     * appropriate when the host already supplies a frame-interpolated source value.
     *
     * @param sampler formula part sampler shared by the model group
     * @param part    target part ID declared by the clip
     * @param input   assigns current formula inputs
     * @return complete frame-domain local motion
     */
    public static TransformMotion frameFormula(
            FormulaTransformSampler sampler,
            String part,
            Consumer<FormulaTransformSampler> input
    ) {
        Objects.requireNonNull(sampler, "sampler");
        if (part == null || part.isBlank()) {
            throw new IllegalArgumentException("Formula part ID must not be blank");
        }
        Objects.requireNonNull(input, "input");
        if (!sampler.parts().contains(part)) {
            throw new IllegalArgumentException("Unknown formula part: " + part);
        }
        return frameTransform(() -> {
            input.accept(sampler);
            return sampler.samplePart(part);
        });
    }

    /**
     * Local axial rotation. Kept as a motion subtype so existing content and docs continue to
     * express wheels naturally while the driver can accept complete transforms.
     */
    public sealed interface Spin extends Motion
            permits Spin.Param, Spin.TickSource, Spin.FrameSource {

        /** Multiplier applied to the source angle; {@code 1} means "same speed as the source". */
        float scale();

        /** A tick spin following a machine parameter 1:1. */
        static Param param(ParameterSpec<Float> angle) {
            return new Param(angle, 1f);
        }

        /** A tick spin following a host-provided angle function 1:1. */
        static TickSource tick(AngleSource angle) {
            return tick(angle, 1f);
        }

        /** A tick spin following a host-provided angle function. */
        static TickSource tick(AngleSource angle, float scale) {
            return new TickSource(angle, scale);
        }

        /** A frame spin following Create's already interpolated angle 1:1. */
        static FrameSource frame(AngleSource angle) {
            return frame(angle, 1f);
        }

        /** A frame spin following Create's already interpolated angle. */
        static FrameSource frame(AngleSource angle, float scale) {
            return new FrameSource(angle, scale);
        }

        /**
         * Axial tick motion driven by a machine parameter.
         *
         * @param angle machine parameter supplying an angle in degrees
         * @param scale finite multiplier on the angle
         */
        record Param(ParameterSpec<Float> angle, float scale) implements Spin {

            /**
             * Creates the motion binding without reading the source.
             *
             * @throws NullPointerException if the angle parameter is null
             * @throws IllegalArgumentException if the scale is not finite
             */
            public Param {
                Objects.requireNonNull(angle, "angle");
                requireFiniteScale(scale);
            }

            /**
             * @return {@link TimeDomain#TICK}
             */
            @Override
            public TimeDomain timeDomain() {
                return TimeDomain.TICK;
            }

            /**
             * Reads the raw machine angle without applying the scale.
             *
             * @param machine associated state machine, or null
             * @return current angle in degrees, or zero if the machine or value is absent
             */
            public float degrees(@Nullable StateMachine<?> machine) {
                if (machine == null) {
                    return 0f;
                }
                Float value = machine.get(angle);
                return value == null ? 0f : value;
            }
        }

        /**
         * Axial motion driven by a host's logical-tick angle function.
         *
         * @param angle tick angle source in degrees
         * @param scale finite multiplier on the angle
         */
        record TickSource(AngleSource angle, float scale) implements Spin {

            /**
             * Creates the motion binding without reading the source.
             *
             * @throws NullPointerException if the angle source is null
             * @throws IllegalArgumentException if the scale is not finite
             */
            public TickSource {
                Objects.requireNonNull(angle, "angle");
                requireFiniteScale(scale);
            }

            /**
             * @return {@link TimeDomain#TICK}
             */
            @Override
            public TimeDomain timeDomain() {
                return TimeDomain.TICK;
            }
        }

        /**
         * Axial motion driven by an already-interpolated host frame angle.
         *
         * @param angle host-frame angle source in degrees
         * @param scale finite multiplier on the angle
         */
        record FrameSource(AngleSource angle, float scale) implements Spin {

            /**
             * Creates the motion binding without reading the source.
             *
             * @throws NullPointerException if the angle source is null
             * @throws IllegalArgumentException if the scale is not finite
             */
            public FrameSource {
                Objects.requireNonNull(angle, "angle");
                requireFiniteScale(scale);
            }

            /**
             * @return {@link TimeDomain#FRAME}
             */
            @Override
            public TimeDomain timeDomain() {
                return TimeDomain.FRAME;
            }
        }

        /**
         * Angle in degrees, interpreted in the explicit tick or frame time domain of the enclosing
         * source record.
         */
        @FunctionalInterface
        interface AngleSource {
            /**
             * Reads the current unscaled angle.
             *
             * @return source angle in degrees
             */
            float degrees();
        }
    }

    private static void requireFiniteScale(float scale) {
        if (!Float.isFinite(scale)) {
            throw new IllegalArgumentException("spin scale must be finite, got " + scale);
        }
    }
}
