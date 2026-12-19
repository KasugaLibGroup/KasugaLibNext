package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackTimeResolution;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetEvaluationContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetOutputEvaluator;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Samples a native model clip selected by a committed playback definition.
 *
 * <p>The definition-to-clip map is presentation configuration. Controllers decide when a
 * definition starts, stops or changes; this evaluator only turns the committed source time into a
 * pose publication.
 */
public final class ModelClipPoseEvaluator implements TargetOutputEvaluator<PoseOutput> {

    private final Supplier<@Nullable ModelInstance> model;
    private final Map<String, String> clipByDefinition;

    /**
     * Creates an evaluator using a live model supplier and a defensive copy of the definition map.
     *
     * @param model supplier of the current model instance, which may return null
     * @param clipByDefinition mapping from playback definition ID to native clip name
     * @throws NullPointerException if the supplier, map, or a map entry is null
     */
    public ModelClipPoseEvaluator(
            Supplier<@Nullable ModelInstance> model,
            Map<String, String> clipByDefinition
    ) {
        this.model = Objects.requireNonNull(model, "model");
        this.clipByDefinition = Map.copyOf(clipByDefinition);
    }

    /**
     * Samples the last matching playback resolution in list order. This selection
     * does not filter by active status. The resolved clip-local source time is
     * clamped to the native clip's duration before sampling.
     *
     * @param context committed step data, including resolved playback times
     * @return sampled pose output, or null if no resolution matches, the model is absent,
     *         or the selected definition's clip does not exist
     */
    @Override
    public @Nullable PoseOutput evaluate(TargetEvaluationContext context) {
        PlaybackTimeResolution selected = null;
        for (PlaybackTimeResolution time : context.playbackTimes()) {
            if (clipByDefinition.containsKey(time.definitionId())) {
                selected = time;
            }
        }
        if (selected == null) {
            return null;
        }
        ModelInstance instance = model.get();
        if (instance == null) {
            return null;
        }
        String clipName = clipByDefinition.get(selected.definitionId());
        AnimationLibrary.Clip<?> clip = instance.getModel().getAnimations().get(clipName);
        if (clip == null) {
            return null;
        }
        float sourceTime = (float) Math.clamp(
                selected.currentSourceLocalTime(), 0.0, clip.duration());
        return new PoseOutput(clip.sample(sourceTime));
    }
}
