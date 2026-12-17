package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationPlayer;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationTimeline;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** Static posing and named animation playback for any Model, composed from the common pose pipeline. */
public final class ModelPosing implements RebindablePoseDriver {
    private ModelInstance instance;
    private final AnimationPlayer<AnimationLibrary.Clip<?>> player;

    /** Creates a posing controller bound to {@code instance}. */
    public ModelPosing(ModelInstance instance) {
        this.instance = Objects.requireNonNull(instance, "instance");
        player = new AnimationPlayer<>(instance);
    }

    /** Returns whether the model contains a clip with the given name. */
    public boolean hasClip(String name) { return instance.getModel().getAnimations().contains(name); }
    /** Returns the owning model instance. */
    public ModelInstance model() { return instance; }
    /** Returns the currently playing clip name, or {@code null}. */
    public String currentClip() {
        var clip = player.currentData();
        return clip == null ? null : clip.name();
    }

    /** Missing names return false and leave the active pose driver unchanged. */
    public boolean play(String name, boolean loop) {
        var clip = instance.getModel().getAnimations().get(name);
        if (clip == null) return false;
        player.play(AnimationLibrary.SAMPLER, clip, loop);
        installDriver();
        return true;
    }

    /** Plays a named clip driven by an external shared {@link AnimationTimeline}. */
    public boolean follow(String name, AnimationTimeline timeline) {
        var clip = instance.getModel().getAnimations().get(name);
        if (clip == null) return false;
        player.follow(AnimationLibrary.SAMPLER, clip, timeline);
        installDriver();
        return true;
    }

    /** Applies a static pose immediately. */
    public void pose(Pose pose) {
        player.play(AnimationLibrary.SAMPLER, AnimationLibrary.pose(pose), false);
        installDriver();
    }

    /** Neutralize this driver's bone/morph/IK channels on the next render sample. */
    public void stop() { pose(Pose.empty()); }
    /** Pauses playback without changing the current sample. */
    public void pause() { player.pause(); }
    /** Resumes playback. */
    public void resume() { player.resume(); }
    /** Moves playback to {@code seconds}. */
    public void seek(float seconds) { player.seek(seconds); }
    /** Sets the playback speed multiplier. */
    public void setSpeed(float speed) { player.setSpeed(speed); }
    /** Returns whether playback is advancing. */
    public boolean isPlaying() { return player.isPlaying(); }
    /** Returns the current clip time in seconds. */
    public float currentTime() { return player.currentTime(); }
    /** Returns the timeline used for playback. */
    public AnimationTimeline timeline() { return player.timeline(); }
    @Override public void tick(float dt) { player.tick(dt); }
    @Override public void sample(float partialTick) { player.sample(partialTick); }

    /** Refresh named clips from the new model, retaining time/speed/pause or an external shared clock. */
    @Override public void rebind(ModelInstance fresh) {
        Objects.requireNonNull(fresh);
        var current = player.currentData();
        var timeline = player.timeline();
        var clock = timeline == null ? null : timeline.snapshot();
        AnimationLibrary.Clip<?> replacement = current == null ? null : current.name() == null ? current
                : fresh.getModel().getAnimations().get(current.name());
        instance = fresh;
        if (replacement == null || clock == null) {
            player.rebind(fresh);
            player.play(AnimationLibrary.SAMPLER, AnimationLibrary.pose(Pose.empty()), false);
        } else {
            player.rebind(fresh, AnimationLibrary.SAMPLER, replacement);
        }
    }

    /** Installs this source through the common binding. */
    private void installDriver() {
        ModelPoseBinding.install(instance, this);
    }
}
