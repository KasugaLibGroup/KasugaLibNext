package cn.kycraft.lattice.rendering.cloud;

import java.util.Objects;

/**
 * Optical and sampling settings for sky clouds.
 *
 * <p>Optical coefficients use world metres (Minecraft blocks). Zero sampling overrides select
 * the quality preset. Spatial reconstruction is independent of history, so detached cameras
 * and discontinuous views remain usable.</p>
 *
 * @param extinction extinction coefficient per block
 * @param erosion density erosion amount in [0, 1]
 * @param detailFrequency density-detail frequency in [1, 32]
 * @param forwardAnisotropy forward scattering anisotropy in [0, 0.9]
 * @param backwardAnisotropy backward scattering anisotropy in [-0.9, 0]
 * @param backwardWeight weight of the backward scattering lobe in [0, 1]
 * @param multipleScattering approximate multiple-scattering strength in [0, 0.8]
 * @param ambientStrength ambient lighting multiplier in [0, 4]
 * @param atmosphereDistance atmosphere thickness in blocks, in [100, 200000]
 * @param viewSteps explicit primary ray-march steps, or zero to use the quality preset
 * @param lightSteps explicit light-march steps, or zero to use the quality preset
 * @param resolutionDivisor explicit resolution divisor, or zero to use the quality preset
 * @param adaptive whether adaptive sampling may be used
 * @param debug debug visualization channel
 * @param colorSpace output color-space contract
 * @param temporal temporal reconstruction mode
 */
public record SkyCloudRendering(float extinction, float erosion, float detailFrequency,
                                float forwardAnisotropy, float backwardAnisotropy, float backwardWeight,
                                float multipleScattering, float ambientStrength, float atmosphereDistance,
                                int viewSteps, int lightSteps, int resolutionDivisor,
                                boolean adaptive, DebugView debug, ColorSpace colorSpace, SkyCloudTemporal temporal) {
    /** Default balanced cloud optics. */
    public static final SkyCloudRendering DEFAULT = new SkyCloudRendering(
            .009f, .12f, 4, .55f, -.25f, .15f, .5f, 1, 22360,
            0, 0, 0, true, DebugView.NONE, ColorSpace.DISPLAY_SRGB);

    public SkyCloudRendering(float extinction, float erosion, float detailFrequency,
                             float forwardAnisotropy, float backwardAnisotropy, float backwardWeight,
                             float multipleScattering, float ambientStrength, float atmosphereDistance,
                             int viewSteps, int lightSteps, int resolutionDivisor, boolean adaptive, DebugView debug, ColorSpace colorSpace) {
        this(extinction, erosion, detailFrequency, forwardAnisotropy, backwardAnisotropy, backwardWeight,
                multipleScattering, ambientStrength, atmosphereDistance, viewSteps, lightSteps, resolutionDivisor,
                adaptive, debug, colorSpace, SkyCloudTemporal.STABLE);
    }

    public SkyCloudRendering {
        Objects.requireNonNull(debug); Objects.requireNonNull(colorSpace); Objects.requireNonNull(temporal);
        for (float v : new float[]{extinction, erosion, detailFrequency, forwardAnisotropy,
                backwardAnisotropy, backwardWeight, multipleScattering, ambientStrength, atmosphereDistance})
            if (!Float.isFinite(v)) throw new IllegalArgumentException("Cloud optics must be finite");
        if (extinction < 0 || extinction > .1f || erosion < 0 || erosion > 1
                || detailFrequency < 1 || detailFrequency > 32
                || forwardAnisotropy < 0 || forwardAnisotropy > .9f
                || backwardAnisotropy < -.9f || backwardAnisotropy > 0
                || backwardWeight < 0 || backwardWeight > 1 || multipleScattering < 0 || multipleScattering > .8f
                || ambientStrength < 0 || ambientStrength > 4 || atmosphereDistance < 100 || atmosphereDistance > 200000
                || (viewSteps != 0 && (viewSteps < 16 || viewSteps > 512))
                || lightSteps < 0 || lightSteps > 8 || resolutionDivisor < 0 || resolutionDivisor > 4)
            throw new IllegalArgumentException("Cloud optics or sampling outside supported range");
    }
    public int viewSteps(SkyCloudSettings.Quality quality) { return viewSteps == 0 ? quality.sampleBudget : viewSteps; }
    public int lightSteps(SkyCloudSettings.Quality quality) { return lightSteps == 0 ? quality.lightSteps : lightSteps; }
    public int resolutionDivisor(SkyCloudSettings.Quality quality) {
        return resolutionDivisor == 0 ? quality.resolutionDivisor : resolutionDivisor;
    }
    public SkyCloudRendering withSampling(int view, int light, int divisor, boolean adaptive) {
        return new SkyCloudRendering(extinction, erosion, detailFrequency, forwardAnisotropy, backwardAnisotropy,
                backwardWeight, multipleScattering, ambientStrength, atmosphereDistance, view, light, divisor, adaptive, debug, colorSpace, temporal);
    }
    public SkyCloudRendering withScattering(float forward, float backward, float backwardMix, float multiple, float ambient) {
        return new SkyCloudRendering(extinction, erosion, detailFrequency, forward, backward, backwardMix, multiple, ambient,
                atmosphereDistance, viewSteps, lightSteps, resolutionDivisor, adaptive, debug, colorSpace, temporal);
    }
    public SkyCloudRendering withDensityDetail(float extinction, float erosion, float frequency) {
        return new SkyCloudRendering(extinction, erosion, frequency, forwardAnisotropy, backwardAnisotropy, backwardWeight,
                multipleScattering, ambientStrength, atmosphereDistance, viewSteps, lightSteps, resolutionDivisor, adaptive, debug, colorSpace, temporal);
    }
    public SkyCloudRendering withDebug(DebugView value) {
        return new SkyCloudRendering(extinction, erosion, detailFrequency, forwardAnisotropy, backwardAnisotropy, backwardWeight,
                multipleScattering, ambientStrength, atmosphereDistance, viewSteps, lightSteps, resolutionDivisor, adaptive, value, colorSpace, temporal);
    }
    public SkyCloudRendering withColorSpace(ColorSpace value) {
        return new SkyCloudRendering(extinction, erosion, detailFrequency, forwardAnisotropy, backwardAnisotropy, backwardWeight,
                multipleScattering, ambientStrength, atmosphereDistance, viewSteps, lightSteps, resolutionDivisor, adaptive, debug, value, temporal);
    }
    public SkyCloudRendering withTemporal(SkyCloudTemporal value) {
        return new SkyCloudRendering(extinction, erosion, detailFrequency, forwardAnisotropy, backwardAnisotropy, backwardWeight,
                multipleScattering, ambientStrength, atmosphereDistance, viewSteps, lightSteps, resolutionDivisor, adaptive, debug, colorSpace, value);
    }
    /** Debug visualization channels for cloud passes. */
    public enum DebugView { NONE, DENSITY, TRANSMITTANCE, RADIANCE, MARCH_STEPS, HISTORY_VALIDITY }
    /**
     * Output color-space contract for the cloud post-process. {@code DISPLAY_SRGB} decodes the
     * host before composition and encodes the result once; {@code LINEAR_HDR} preserves linear
     * radiance for HDR pipelines.
     */
    public enum ColorSpace { DISPLAY_SRGB, LINEAR_HDR }
}
