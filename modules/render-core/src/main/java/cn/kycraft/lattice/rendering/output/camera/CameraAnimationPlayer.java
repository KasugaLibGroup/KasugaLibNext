package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationClip;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationSource;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationTimeline;
import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.Objects;
import java.util.function.Supplier;

/** Camera write adapter over a private animation Scope. Operations belong to the render thread. */
public final class CameraAnimationPlayer {
    private Supplier<WorldCameraView> provider;
    private final Runnable checkAccess;
    private final AnimationSource<CameraAnimationClip, CameraPose> source;
    private final ScopedCameraPosePlayback playback = new ScopedCameraPosePlayback();

    /**
     * Creates a player whose unanimated channels come from a live camera view.
     *
     * @param provider non-null supplier that returns a non-null camera view
     */
    public CameraAnimationPlayer(Supplier<WorldCameraView> provider) { this(provider, () -> {}); }

    CameraAnimationPlayer(Supplier<WorldCameraView> provider, Runnable checkAccess) {
        this(provider, checkAccess, CameraClipSampler.INSTANCE);
    }

    CameraAnimationPlayer(
            Supplier<WorldCameraView> provider,
            Runnable checkAccess,
            AnimationSource<CameraAnimationClip, CameraPose> source
    ) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.checkAccess = Objects.requireNonNull(checkAccess, "checkAccess");
        this.source = Objects.requireNonNull(source, "source");
    }

    void updatePose(Supplier<WorldCameraView> provider) {
        checkAccess.run();
        this.provider = Objects.requireNonNull(provider, "provider");
        playback.stop();
    }

    void detach() { playback.stop(); provider = null; }

    /**
     * Starts a standalone clip from zero at normal speed. Missing channels keep the live view's values.
     *
     * @param clip camera animation clip
     * @param loop whether playback repeats
     * @throws IllegalArgumentException if the clip is null
     */
    public void play(CameraAnimationClip clip, boolean loop) {
        checkAccess.run(); playback.play(source, clip, loop);
    }

    /**
     * Starts standalone playback of a named camera track.
     *
     * @param clip source animation clip
     * @param camera exact logical camera track name
     * @param loop whether standalone playback repeats
     * @throws IllegalArgumentException if the named camera track is absent
     */
    public void play(AnimationClip clip, String camera, boolean loop) {
        checkAccess.run(); play(CameraAnimationClip.from(clip, camera), loop);
    }

    /**
     * Binds a clip to an external timeline that can be shared with models and other cameras.
     * Camera ticks do not advance this clock.
     *
     * @param clip camera animation clip
     * @param timeline external clock to follow
     * @throws IllegalArgumentException if the timeline is this player's owned clock
     */
    public void follow(CameraAnimationClip clip, AnimationTimeline timeline) {
        checkAccess.run();
        if (playback.ownedTimeline() == Objects.requireNonNull(timeline, "timeline")) {
            throw new IllegalArgumentException(
                    "Cannot follow this camera's owned clock; use an external timeline");
        }
        playback.follow(source, clip, timeline);
    }

    /**
     * Follows an external clock using a named camera track.
     *
     * @param clip source animation clip
     * @param camera exact logical camera track name
     * @param timeline external clock, not this player's owned clock
     * @throws IllegalArgumentException if the track is absent or the clock is owned by this player
     */
    public void follow(AnimationClip clip, String camera, AnimationTimeline timeline) {
        checkAccess.run(); follow(CameraAnimationClip.from(clip, camera), timeline);
    }

    /** Detach only this target. An external shared clock and its other targets keep playing. */
    public void stop() { checkAccess.run(); playback.stop(); }
    /**
     * Pauses the current animation. When following an external clock, pauses it and all its followers.
     */
    public void pause() { checkAccess.run(); playback.pause(); }
    /**
     * Resumes playback if it has not reached a non-looping endpoint.
     * When following an external clock, forwards the request to that shared clock.
     */
    public void resume() { checkAccess.run(); playback.resume(); }
    /**
     * Moves playback to an elapsed time without interpolating from the previous position.
     * When following an external clock, this also moves its other followers.
     *
     * @param seconds finite, non-negative elapsed time in seconds
     * @throws IllegalArgumentException if time is negative or not finite
     */
    public void seek(float seconds) { checkAccess.run(); playback.seek(seconds); }
    /**
     * Sets the playback rate, forwarding to the shared clock when following one.
     *
     * @param speed finite, non-negative rate; one is normal speed
     * @throws IllegalArgumentException if the rate is negative or not finite
     */
    public void setSpeed(float speed) { checkAccess.run(); playback.setSpeed(speed); }
    /**
     * Returns whether playback is marked active and playing on its effective clock.
     */
    public boolean isPlaying() { checkAccess.run(); return playback.isPlaying(); }
    /**
     * Returns elapsed clock seconds, not the wrapped sample position of a looping clip.
     * A followed clock with no snapshot reports zero; stopping standalone playback can retain the last elapsed value.
     */
    public double currentTime() { checkAccess.run(); return playback.currentTime(); }
    /**
     * Returns the bound camera clip, or {@code null} when no clip is bound.
     */
    public CameraAnimationClip currentClip() { checkAccess.run(); return playback.currentData(); }
    /**
     * Returns the external clock when following, the owned clock for standalone playback,
     * or {@code null} when inactive. Use this player to advance its owned clock.
     */
    public AnimationTimeline timeline() { checkAccess.run(); return playback.timeline(); }

    /**
     * Advances standalone playback; a followed clock is never advanced by this call.
     *
     * @param dt elapsed host time in seconds, finite and non-negative
     * @throws IllegalArgumentException if the delta is negative or not finite
     */
    public void tick(float dt) {
        checkAccess.run();
        if (!Float.isFinite(dt) || dt < 0) throw new IllegalArgumentException("Delta time must be finite and non-negative");
        playback.tick(dt);
    }

    /**
     * Samples the camera view without advancing the clock. With no sampled pose, returns the live
     * provider's view. Sampling requires a player that is still attached to its provider.
     *
     * @param partialTick finite interpolation fraction, clamped to zero through one
     * @return the resulting world-space camera view
     * @throws IllegalArgumentException if the interpolation fraction is not finite
     */
    public WorldCameraView sample(float partialTick) {
        checkAccess.run();
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("Partial tick must be finite");
        var base = Objects.requireNonNull(provider.get(), "Camera provider returned null");
        var pose = playback.sample(partialTick);
        return pose == null ? base : pose.apply(base);
    }
}
