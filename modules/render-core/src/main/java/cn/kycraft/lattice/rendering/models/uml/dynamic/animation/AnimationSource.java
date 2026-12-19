package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

/**
 * Pure, format-specific evaluation independent of playback state.
 *
 * @param <T> source data type
 * @param <R> sampled output type, such as a model pose or camera pose
 */
public interface AnimationSource<T, R> {
    /**
     * Reports the source duration without advancing any playback clock.
     *
     * @param data format-specific source data
     * @return duration in seconds
     */
    float duration(T data);
    /**
     * Evaluates a source at a caller-supplied clip time without advancing any playback clock.
     *
     * @param data format-specific source data
     * @param time clip-local time in seconds after playback normalization
     * @return the sampled output
     */
    R sample(T data, float time);
}
