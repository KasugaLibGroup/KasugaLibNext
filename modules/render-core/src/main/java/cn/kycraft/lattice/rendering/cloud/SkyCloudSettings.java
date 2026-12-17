package cn.kycraft.lattice.rendering.cloud;

import java.util.Objects;
import java.util.List;

/**
 * World units and absolute layer altitudes for a sky cloud field.
 *
 * <p>The nine-argument constructor derives three layers; {@code maxHeight} also controls
 * embedded cumulonimbus growth. Settings are immutable; use the {@code with*} methods to
 * derive variants.</p>
 *
 * @param seed deterministic weather seed
 * @param cellSize cloud cell size in blocks
 * @param baseHeight base layer altitude in blocks
 * @param maxHeight vertical growth budget in blocks
 * @param coverage global cloud coverage in [0, 1]
 * @param distance render distance in blocks
 * @param windX wind velocity along X
 * @param windZ wind velocity along Z
 * @param quality quality preset
 * @param layers one to four explicit cloud layers
 * @param rendering optical and sampling settings
 */
public record SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight,
                               float coverage, float distance, float windX, float windZ, Quality quality,
                               List<SkyCloudLayer> layers, SkyCloudRendering rendering) {
    /** Default balanced cloud field. */
    public static final SkyCloudSettings DEFAULT = new SkyCloudSettings(124, 2400, 900, 3000,
            .60f, 30000, 8, 3, Quality.BALANCED);
    public static final SkyCloudSettings SCATTERED = DEFAULT.withCoverage(.38f);
    public static final SkyCloudSettings CLOUDY = DEFAULT.withCoverage(.80f);
    public static final SkyCloudSettings OVERCAST = DEFAULT.withCoverage(.98f);

    public SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight, float coverage,
                            float distance, float windX, float windZ, Quality quality) {
        this(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality,
                List.of(new SkyCloudLayer(SkyCloudLayer.Type.CUMULUS, baseHeight, Math.max(32, maxHeight * .7f), 5200, 0),
                        new SkyCloudLayer(SkyCloudLayer.Type.STRATIFORM, baseHeight + maxHeight * .6f, Math.max(32, maxHeight * .3f), 3400, -.08f),
                        new SkyCloudLayer(SkyCloudLayer.Type.CIRRUS, baseHeight + maxHeight * 1.5f, Math.max(32, maxHeight * .2f), 8000, -.12f)));
    }

    public SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight, float coverage,
                            float distance, float windX, float windZ, Quality quality, List<SkyCloudLayer> layers) {
        this(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, SkyCloudRendering.DEFAULT);
    }

    public SkyCloudSettings {
        Objects.requireNonNull(quality);
        Objects.requireNonNull(rendering);
        layers = List.copyOf(layers);
        if (layers.isEmpty() || layers.size() > 4) throw new IllegalArgumentException("Cloud field needs 1..4 layers");
        for (float value : new float[]{cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ})
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Cloud settings must be finite");
        if (cellSize < 128 || cellSize > 10000 || maxHeight < 64 || maxHeight > 10000
                || coverage < 0 || coverage > 1 || distance < cellSize || distance > cellSize * 14
                || Math.abs(baseHeight) > 100000 || Math.abs(windX) > 1000 || Math.abs(windZ) > 1000)
            throw new IllegalArgumentException("Cloud field settings outside supported range");
    }
    public SkyCloudSettings withCoverage(float value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, value, distance, windX, windZ, quality, layers, rendering);
    }
    public SkyCloudSettings withQuality(Quality value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, value, layers, rendering);
    }
    public SkyCloudSettings withSeed(int value) {
        return new SkyCloudSettings(value, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, rendering);
    }
    public SkyCloudSettings withLayers(List<SkyCloudLayer> value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, value, rendering);
    }
    public SkyCloudSettings withRendering(SkyCloudRendering value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, value);
    }
    public SkyCloudSettings withWind(float x, float z) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, x, z, quality, layers, rendering);
    }
    /** Sampling presets trading resolution and step cost for visual fidelity. */
    public enum Quality {
        FAST(3, 112, 2), BALANCED(2, 160, 4), HIGH(1, 256, 6);
        public final int resolutionDivisor, sampleBudget, lightSteps;
        Quality(int divisor, int budget, int lighting) {
            resolutionDivisor = divisor; sampleBudget = budget; lightSteps = lighting;
        }
    }
}
