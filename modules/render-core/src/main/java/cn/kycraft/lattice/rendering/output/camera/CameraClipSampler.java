package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationSource;

import java.util.EnumMap;

/** Camera output adapter for the same playback engine used by model AnimationSampler implementations. */
public final class CameraClipSampler implements AnimationSource<CameraAnimationClip, CameraPose> {
    /**
     * Shared stateless sampler for camera animation clips.
     */
    public static final CameraClipSampler INSTANCE = new CameraClipSampler();
    private CameraClipSampler() {}
    /**
     * Returns the clip's declared duration in seconds.
     *
     * @param data camera animation clip
     * @return clip duration
     */
    public float duration(CameraAnimationClip data) { return data.durationSeconds(); }

    /**
     * Evaluates all declared camera tracks, clamping time to the clip end without wrapping.
     *
     * @param data camera animation clip
     * @param time finite, non-negative time in seconds
     * @return pose containing only the sampled channels
     * @throws IllegalArgumentException if the sample time is negative or not finite
     */
    public CameraPose sample(CameraAnimationClip data, float time) {
        if (!Float.isFinite(time) || time < 0) throw new IllegalArgumentException("Sample time must be finite and non-negative");
        time = Math.min(time, data.durationSeconds());
        var channels = new EnumMap<CameraAnimationClip.Channel, Double>(CameraAnimationClip.Channel.class);
        for (var track : data.tracks()) channels.put(track.channel(), track.sample(time));
        return new CameraPose(channels);
    }
}
