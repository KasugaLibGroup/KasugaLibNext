package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.PoseDriver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RebindablePoseDriver;

import java.util.Objects;

/**
 * Format-agnostic playback clock + write end: the animation {@link PoseDriver} implementation.
 * A single {@link AnimationPlayer} plays any {@link AnimationSampler} / data pair:
 *
 * <ul>
 *   <li><b>Standalone {@link #play} — private Scope.</b> The Scope owns logical time and samples the
 *       animation source while publishing each fixed substep. It also exposes a compatibility
 *       {@link AnimationTimeline} for existing shared-clock followers.</li>
 *   <li><b>Shared {@link #follow} — external clock.</b> A private Scope observes a timeline supplied by
 *       another owner, publishes committed poses, and never advances that timeline itself.</li>
 *   <li><b>{@link #sample(float)} — render thread, per frame.</b> Both clock modes resolve committed
 *       substep poses; render sampling does not call the animation source again.</li>
 * </ul>
 *
 * <p><b>Clock semantics (locked).</b> {@code tick} advances {@code seconds} monotonically by
 * {@code dt·speed}. Loop boundaries publish both endpoint poses, so render interpolation cannot blend
 * the end and start of separate iterations. On a non-loop clip, reaching {@code duration} clamps the
 * clock, stops advancement ({@link #isPlaying()} → false), and {@code sample} keeps writing the final
 * frame until {@link #stop()}.
 *
 * <p>The driver owns the sink (a model's state machine, if any, keeps its own); on resource-reload rebind,
 * {@link #rebind(ModelInstance)} swaps only the sink target — playback progress survives.
 *
 * @param <T> the animation data type played through the attached {@link AnimationSampler}
 */
public final class AnimationPlayer<T> implements RebindablePoseDriver {

    private ModelInstance model;
    private final ScopedPlayerPosePlayback<T> scopedPlayback;

    /**
     * Creates a pose driver targeting the specified model. No playback starts until a clip is attached.
     *
     * @param model render-model instance that receives sampled poses
     */
    public AnimationPlayer(ModelInstance model) {
        this.model = model;
        this.scopedPlayback = new ScopedPlayerPosePlayback<>(model);
    }

    /**
     * Returns the current pose destination, including any replacement installed by rebind.
     */
    public ModelInstance model() {
        return model;
    }

    /**
     * Starts standalone playback from time zero at normal speed, replacing any existing binding.
     *
     * @param sampler source evaluator
     * @param data animation data accepted by the sampler
     * @param loop whether playback repeats
     */
    public void play(AnimationSampler<T> sampler, T data, boolean loop) {
        scopedPlayback.play(sampler, data, loop);
    }

    /**
     * Uses an external timeline as the clock for this pose driver. This driver never advances it.
     *
     * @param sampler source evaluator
     * @param data animation data accepted by the sampler
     * @param timeline external timeline; it need not have started yet
     * @throws IllegalArgumentException if the timeline is this player's owned clock
     */
    public void follow(AnimationSampler<T> sampler, T data, AnimationTimeline timeline) {
        Objects.requireNonNull(timeline, "timeline");
        if (scopedPlayback.ownedTimeline() == timeline) {
            throw new IllegalArgumentException(
                    "Cannot follow this player's owned clock; use an external timeline");
        }
        scopedPlayback.follow(sampler, data, timeline);
    }

    /**
     * Returns the external timeline when following one, the owned compatibility clock for standalone
     * playback, or {@code null} when no clip is attached. Advance owned playback through {@link #tick(float)}.
     */
    public AnimationTimeline timeline() {
        return scopedPlayback.timeline();
    }
    /**
     * Pauses standalone playback or pauses the external timeline and all its followers.
     */
    public void pause() {
        scopedPlayback.pause();
    }

    /**
     * Resumes paused playback unless a non-looping clip has completed.
     * In shared mode the request is forwarded to the external timeline.
     */
    public void resume() {
        scopedPlayback.resume();
    }

    /**
     * Moves playback without interpolating from the previous time. A non-looping standalone clip
     * clamps at its duration; in shared mode this also seeks the other followers.
     *
     * @param seconds finite, non-negative elapsed time in seconds
     * @throws IllegalArgumentException if elapsed time is negative or not finite
     */
    public void seek(float seconds) {
        scopedPlayback.seek(seconds);
    }

    /**
     * Detaches this driver, clears its contributed pose, and stops further writes until a clip is
     * played or followed again. An external timeline continues independently.
     */
    public void stop() {
        scopedPlayback.stop();
    }

    /**
     * Returns whether the attached playback clock is marked playing. A completed one-shot can still write its final pose.
     */
    public boolean isPlaying() {
        return scopedPlayback.isPlaying();
    }

    /**
     * Changes the attached playback rate without restarting the clip. In shared mode this updates
     * the external timeline, including its other followers. A zero rate is not a pause.
     *
     * @param speed finite, non-negative rate; one is normal speed
     * @throws IllegalArgumentException if the rate is negative or not finite
     */
    public void setSpeed(float speed) {
        scopedPlayback.setSpeed(speed);
    }

    /**
     * Returns elapsed clock seconds for status displays. Loop time is not wrapped, and a seek
     * can move it backward. A followed timeline with no snapshot reports zero.
     */
    public float currentTime() {
        return (float) scopedPlayback.currentTime();
    }

    /** The data currently being played, or {@code null} when stopped (debug). */
    public T currentData() {
        return scopedPlayback.data();
    }

    /**
     * Advances standalone playback on the host tick thread and publishes completed logical poses.
     * Negative or non-finite deltas are ignored. In shared mode, the external owner advances the clock.
     *
     * @param dt elapsed host time in seconds
     */
    @Override
    public void tick(float dt) {
        scopedPlayback.tick(dt);
    }

    /**
     * Render-thread per-frame sample. Playback resolves the committed substep poses at the interpolated
     * logical time. No-op until {@link #play} or {@link #follow}; render sampling never calls the
     * animation source.
     * <p>A completed non-loop clip keeps its snapshot (playing=false) so the final frame is still
     * written — "play once" holds the last pose instead of freezing one tick early. {@link #stop}
     * drops the snapshot and stops writing entirely.
     *
     * @param partialTick finite interpolation fraction; active playback clamps it to zero through one
     * @throws IllegalArgumentException if the fraction is not finite while playback is attached
     */
    @Override
    public void sample(float partialTick) {
        scopedPlayback.sample(partialTick);
    }

    /**
     * Re-target a fresh {@link ModelInstance} (resource reload / model rebind): install a new
     * {@link cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ModelInstancePoseSink} for {@code fresh}.
     * Playback progress is unchanged.
     *
     * @param fresh non-null destination model instance
     */
    public void rebind(ModelInstance fresh) {
        scopedPlayback.rebind(fresh);
        this.model = fresh;
    }

    /**
     * Replaces source data and retargets pose writes without changing the effective clock instance.
     * For standalone one-shot playback, a shorter replacement clip can clamp elapsed time at its end.
     * When inactive, the destination changes but no new playback is created.
     *
     * @param fresh model instance that receives future pose writes
     * @param sampler replacement evaluator
     * @param data replacement animation data
     */
    public void rebind(ModelInstance fresh, AnimationSampler<T> sampler, T data) {
        scopedPlayback.retarget(sampler, data);
        scopedPlayback.rebind(fresh);
        this.model = fresh;
    }

}
