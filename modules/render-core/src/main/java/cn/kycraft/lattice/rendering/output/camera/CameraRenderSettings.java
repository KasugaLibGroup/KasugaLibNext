package cn.kycraft.lattice.rendering.output.camera;

import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration owned by one camera, never written to the user's options.
 *
 * @param renderDistance render distance in chunks
 * @param quality quality preset
 * @param shader per-camera shader selection
 * @param resourcePacks ordered immutable list of absolute, normalized pack paths
 * @param mipmapLevels mipmap level count
 * @param ambientOcclusion whether ambient occlusion is enabled
 * @param framesPerSecond render rate in frames per second, or zero for every host frame
 */
public record CameraRenderSettings(int renderDistance, Quality quality, Shader shader,
                                   List<Path> resourcePacks, int mipmapLevels, boolean ambientOcclusion,
                                   int framesPerSecond) {
    /**
     * Creates settings that render on every host frame.
     *
     * @param renderDistance render distance in chunks
     * @param quality quality preset
     * @param shader shader settings
     * @param resourcePacks ordered resource pack paths
     * @param mipmapLevels mipmap levels, from zero through four
     * @param ambientOcclusion whether ambient occlusion is enabled
     */
    public CameraRenderSettings(int renderDistance, Quality quality, Shader shader,
                                List<Path> resourcePacks, int mipmapLevels, boolean ambientOcclusion) {
        this(renderDistance, quality, shader, resourcePacks, mipmapLevels, ambientOcclusion, 0);
    }

    /**
     * Changes the frame rate without changing the other render settings.
     *
     * @param fps frame rate from zero through 1,000,000,000; zero renders every host frame
     * @return a settings record with the updated rate
     * @throws IllegalArgumentException if the rate is outside the accepted range
     */
    public CameraRenderSettings withFrameRate(int fps) {
        return new CameraRenderSettings(renderDistance, quality, shader, resourcePacks, mipmapLevels, ambientOcclusion, fps);
    }

    /**
     * Creates settings with no extra resource packs, zero mipmap levels and ambient occlusion enabled.
     *
     * @param renderDistance render distance in chunks
     * @param quality quality preset
     * @param shader shader settings
     */
    public CameraRenderSettings(int renderDistance, Quality quality, Shader shader) {
        this(renderDistance, quality, shader, List.of(), 0, true);
    }
    /** Per-camera quality presets. */
    public enum Quality {
        /** Favors rendering speed. */
        FAST,
        /** Favors visual quality. */
        FANCY
    }
    /**
     * Shader selection and options for one camera.
     *
     * @param pack shader pack directory or ZIP; {@code null} disables shaders
     * @param options option names and values, copied into an unmodifiable map
     */
    public record Shader(Path pack, Map<String, String> options) {
        /**
         * Creates a selection without loading the pack, with an immutable copy of the options.
         *
         * @param pack shader pack directory, ZIP or {@code null}
         * @param options non-null map with non-null keys and values
         */
        public Shader { options = Map.copyOf(options); }
        /** Returns a selection with shaders disabled and no options. */
        public static Shader disabled() { return new Shader(null, Map.of()); }
        /**
         * Selects a pack without loading it or overriding its options.
         *
         * @param path non-null shader pack directory or ZIP
         * @return shader selection for the given path
         */
        public static Shader pack(Path path) { return new Shader(Objects.requireNonNull(path), Map.of()); }
    }
    /**
     * Validates settings and stores resource pack paths as absolute, normalized paths without opening them.
     *
     * @param renderDistance render distance in chunks, from two through 32
     * @param quality non-null quality preset
     * @param shader non-null shader settings
     * @param resourcePacks ordered resource pack paths
     * @param mipmapLevels mipmap levels, from zero through four
     * @param ambientOcclusion whether ambient occlusion is enabled
     * @param framesPerSecond rate from zero through 1,000,000,000; zero means every host frame
     * @throws IllegalArgumentException if render distance, mipmap levels or frame rate is out of range
     */
    public CameraRenderSettings {
        if (framesPerSecond < 0 || framesPerSecond > 1_000_000_000)
            throw new IllegalArgumentException("Invalid camera frame rate");
        if (renderDistance < 2 || renderDistance > 32)
            throw new IllegalArgumentException("Render distance must be between 2 and 32 chunks");
        Objects.requireNonNull(quality); Objects.requireNonNull(shader);
        resourcePacks = resourcePacks.stream().map(p -> p.toAbsolutePath().normalize()).toList();
        if (mipmapLevels < 0 || mipmapLevels > 4) throw new IllegalArgumentException("Mipmap levels must be between 0 and 4");
    }
    /**
     * Returns the default: eight chunks, fancy quality, no shader pack, no extra resource packs,
     * zero mipmap levels, ambient occlusion enabled and a frame on every host frame.
     */
    public static CameraRenderSettings defaults() {
        return new CameraRenderSettings(8, Quality.FANCY, Shader.disabled());
    }
}
