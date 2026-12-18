package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Inputs available while one model writes its animation slots for a render frame.
 *
 * @param frameToken identity of this render frame
 * @param interpolationAlpha interpolation fraction in the inclusive range from zero to one
 * @param frameInputs inputs read only in the render phase
 */
public record RenderSampleContext(
        RenderFrameToken frameToken,
        double interpolationAlpha,
        FrameInputSnapshot frameInputs) {

    /**
     * Creates a render request without changing logical animation state.
     *
     * @param frameToken non-null identity of the render frame
     * @param interpolationAlpha finite interpolation fraction from zero through one
     * @param frameInputs non-null frame-only values; use {@link FrameInputSnapshot#empty()} when absent
     * @throws IllegalArgumentException if the interpolation fraction is not finite or outside [0, 1]
     */
    public RenderSampleContext {
        Objects.requireNonNull(frameToken, "frameToken");
        if (!Double.isFinite(interpolationAlpha)
                || interpolationAlpha < 0.0
                || interpolationAlpha > 1.0) {
            throw new IllegalArgumentException(
                    "interpolationAlpha must be finite and in [0, 1]: " + interpolationAlpha);
        }
        Objects.requireNonNull(frameInputs, "frameInputs");
    }
}
