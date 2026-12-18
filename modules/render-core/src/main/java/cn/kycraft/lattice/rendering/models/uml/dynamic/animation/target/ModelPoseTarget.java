package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.target;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutputInterpolator;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTarget;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTargetRef;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.Continuity;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.OutputState;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderFrameToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublication;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ModelInstancePoseSink;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Render endpoint for the model-pose channel.
 *
 * <p>The target only stores committed pose results and resolves them while sampling one render
 * frame. It never advances animation sources or logical time. Rebinding changes the destination
 * model while preserving the latest publication.
 */
public final class ModelPoseTarget implements AnimationTarget<PoseOutput> {

    private static final AnimationTargetRef REF = AnimationTargetRef.modelPose();

    private final PoseOutputInterpolator interpolator = new PoseOutputInterpolator();

    @Nullable
    private ModelInstance model;
    @Nullable
    private ModelInstancePoseSink sink;
    @Nullable
    private TargetPublication<PoseOutput> publication;
    @Nullable
    private RenderFrameToken lastSampleToken;
    private boolean closed;

    /**
     * Creates a pose endpoint without publishing an initial pose.
     *
     * @param model non-null destination model
     */
    public ModelPoseTarget(ModelInstance model) {
        this.model = Objects.requireNonNull(model, "model");
        this.sink = new ModelInstancePoseSink(model);
    }

    @Override
    public AnimationTargetRef ref() {
        return REF;
    }

    /**
     * Stores the latest committed pose publication without writing to the model.
     *
     * @param publication committed state addressed to the model-pose target
     * @throws IllegalArgumentException if it targets a different slot
     * @throws IllegalStateException if this target has been closed
     */
    @Override
    public synchronized void publish(TargetPublication<PoseOutput> publication) {
        Objects.requireNonNull(publication, "publication");
        if (closed) {
            throw new IllegalStateException("model pose target is closed");
        }
        if (!REF.equals(publication.ref())) {
            throw new IllegalArgumentException(
                    "publication target must be " + REF + ": " + publication.ref());
        }
        this.publication = publication;
    }

    /**
     * Samples the stored publication, if any, without advancing logical time.
     *
     * @param context render frame token and interpolation fraction
     */
    @Override
    public synchronized void sample(RenderSampleContext context) {
        TargetPublication<PoseOutput> currentPublication = publication;
        if (currentPublication == null) {
            return;
        }
        sample(currentPublication, context);
    }

    /**
     * Samples the supplied completed revision, not the latest independently published revision.
     * A repeated frame token is skipped; rebinding clears the token.
     *
     * @param publication pose state from this render's publication batch
     * @param context render frame token and interpolation fraction
     */
    @Override
    public synchronized void sample(
            TargetPublication<PoseOutput> publication,
            RenderSampleContext context
    ) {
        Objects.requireNonNull(publication, "publication");
        Objects.requireNonNull(context, "context");
        if (context.frameToken().equals(lastSampleToken)) {
            return;
        }
        lastSampleToken = context.frameToken();
        ModelInstancePoseSink currentSink = sink;
        if (currentSink == null) {
            return;
        }
        if (publication.outputState() instanceof OutputState.Active<PoseOutput> active
                && active.continuity() == Continuity.INTERPOLATE && active.previousOutput() != null
                && currentSink.tryApplyBoneBlend(active.previousOutput().pose(),
                        active.currentOutput().pose(), (float) context.interpolationAlpha())) {
            return;
        }
        Pose pose = interpolator.interpolate(
                publication.outputState(), context.interpolationAlpha());
        currentSink.applyPose(pose);
    }

    /**
     * Moves subsequent render writes to another model. The publication, including its revision and
     * previous/current outputs, remains unchanged. Code-owned bone visibility is inherited by name.
     */
    public synchronized void rebind(ModelInstance model) {
        Objects.requireNonNull(model, "model");
        if (closed) {
            throw new IllegalStateException("model pose target is closed");
        }
        if (this.model == model) {
            return;
        }
        if (this.model != null) {
            this.model.getSkeletonInstance().copyMissingBoneVisibilityTo(model.getSkeletonInstance());
        }
        if (sink != null) {
            sink.clearBoneVisibility();
        }
        this.model = model;
        this.sink = new ModelInstancePoseSink(model);
        this.lastSampleToken = null;
    }

    /**
     * @return the currently bound model, or null once the target is closed
     */
    public synchronized @Nullable ModelInstance model() {
        return model;
    }

    /**
     * Applies the empty pose, then discards the sink, model and publication.
     * Closing the target does not close the model itself; repeated calls do nothing.
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (sink != null) {
            sink.applyPose(Pose.empty());
        }
        sink = null;
        model = null;
        publication = null;
        lastSampleToken = null;
    }
}
