package cn.kycraft.lattice.rendering.lighting;

import java.util.Objects;

/**
 * Immutable world-space light settings, independent of Minecraft and graphics APIs.
 *
 * <p>Use {@link #point(double, double, double)}, {@link #area(double, double, double, float, float)}
 * or {@link #volumetric(double, double, double)} to start a builder. Coordinates are world blocks
 * (doubles), {@code range} is in blocks, and intensity is a relative artistic value rather than
 * a physical photometric unit. Color temperature is optional through
 * {@link LightColor#temperature(float)}.</p>
 *
 * <pre>{@code
 * LightSource lamp = LightSource.point(0, 3, 0)
 *         .temperature(2700)
 *         .intensity(30)
 *         .range(14)
 *         .build();
 * }</pre>
 *
 * @param type point, rectangular area or volumetric emitter
 * @param x world-space X coordinate
 * @param y world-space Y coordinate
 * @param z world-space Z coordinate
 * @param range maximum influence radius in blocks
 * @param color linear RGB tint
 * @param intensity relative emission strength; zero disables the light
 * @param width emitting rectangle width in blocks (area lights only)
 * @param height emitting rectangle height in blocks (area lights only)
 * @param yaw rectangle yaw in degrees
 * @param pitch rectangle pitch in degrees; positive values point downward
 * @param twoSided whether an area light emits from both faces
 * @param density scattering/extinction per block for volumetric lights
 * @param anisotropy Henyey-Greenstein scattering anisotropy in [-0.9, 0.9]
 */
public record LightSource(Type type, double x, double y, double z, float range,
                          LightColor color, float intensity, float width, float height,
                          float yaw, float pitch, boolean twoSided, float density, float anisotropy) {
    /** Supported light shapes. */
    public enum Type {
        /** Omnidirectional emitter located at one point. */
        POINT,
        /** Rectangular emitter with an orientation and one or two emitting faces. */
        AREA,
        /** Point-shaped emitter that scatters light through a medium. */
        VOLUMETRIC
    }

    /**
     * Validates the immutable light settings.
     *
     * @throws IllegalArgumentException if a position or setting is non-finite or outside its allowed range
     */
    public LightSource {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(color, "color");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Light position must be finite");
        }
        positive(range, "range");
        positive(width, "width");
        positive(height, "height");
        nonnegative(intensity, "intensity");
        nonnegative(density, "density");
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !Float.isFinite(anisotropy) || Math.abs(anisotropy) > .9f) {
            throw new IllegalArgumentException("Rotation must be finite; anisotropy must be in [-0.9, 0.9]");
        }
    }

    /**
     * Starts a point-light builder at a world-space position.
     *
     * @param x world-space X coordinate in blocks
     * @param y world-space Y coordinate in blocks
     * @param z world-space Z coordinate in blocks
     * @return a builder configured for a point light
     */
    public static Builder point(double x, double y, double z) {
        return new Builder(Type.POINT, x, y, z);
    }

    /**
     * Starts a rectangular area-light builder at a world-space position.
     *
     * @param x world-space X coordinate in blocks
     * @param y world-space Y coordinate in blocks
     * @param z world-space Z coordinate in blocks
     * @param width emitting width in blocks
     * @param height emitting height in blocks
     * @return a builder configured for an area light
     */
    public static Builder area(double x, double y, double z, float width, float height) {
        return new Builder(Type.AREA, x, y, z).size(width, height);
    }

    /**
     * Starts a volumetric-light builder at a world-space position.
     *
     * @param x world-space X coordinate in blocks
     * @param y world-space Y coordinate in blocks
     * @param z world-space Z coordinate in blocks
     * @return a builder configured for a volumetric light
     */
    public static Builder volumetric(double x, double y, double z) {
        return new Builder(Type.VOLUMETRIC, x, y, z);
    }

    /**
     * Copies all settings into a mutable builder.
     *
     * @return a builder initialized from this source
     */
    public Builder toBuilder() {
        return new Builder(type, x, y, z).range(range).color(color).intensity(intensity)
                .size(width, height).rotation(yaw, pitch).twoSided(twoSided).medium(density, anisotropy);
    }

    /**
     * Returns a conservative local-space sphere radius that encloses the light's influence
     * and, for an area light, its emitting rectangle.
     *
     * @return the enclosing radius in blocks
     */
    public double boundsRadius() {
        return range + (type == Type.AREA ? Math.hypot(width, height) * .5 : 0);
    }

    private static void positive(float value, String name) {
        if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException(name + " must be finite and positive");
    }

    private static void nonnegative(float value, String name) {
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException(name + " must be finite and nonnegative");
    }

    /** Fluent builder shared by all light types. */
    public static final class Builder {
        private final Type type;
        private double x;
        private double y;
        private double z;
        private float range = 16;
        private LightColor color = LightColor.WHITE;
        private float intensity = 4;
        private float width = 1;
        private float height = 1;
        private float yaw;
        private float pitch;
        private boolean twoSided;
        private float density = .08f;
        private float anisotropy;

        private Builder(Type type, double x, double y, double z) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /**
         * Sets the light's world-space position.
         *
         * @param x world-space X coordinate in blocks
         * @param y world-space Y coordinate in blocks
         * @param z world-space Z coordinate in blocks
         * @return this builder
         */
        public Builder position(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        /**
         * Sets the influence radius in blocks.
         *
         * @param value finite, positive radius; validated when {@link #build()} is called
         * @return this builder
         */
        public Builder range(float value) { range = value; return this; }
        /**
         * Sets an explicit linear-RGB tint.
         *
         * @param value tint to use
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        public Builder color(LightColor value) { color = Objects.requireNonNull(value); return this; }
        /**
         * Sets the tint from a black-body color temperature.
         *
         * @param kelvin temperature from 1000 K through 40000 K
         * @return this builder
         * @throws IllegalArgumentException if the temperature is outside the supported range
         */
        public Builder temperature(float kelvin) { return color(LightColor.temperature(kelvin)); }
        /**
         * Sets the relative artistic intensity; zero disables emission.
         *
         * @param value finite, nonnegative intensity; validated when {@link #build()} is called
         * @return this builder
         */
        public Builder intensity(float value) { intensity = value; return this; }
        /**
         * Sets the emitting rectangle size in blocks. Dimensions are checked when
         * {@link #build()} is called.
         *
         * @param width finite, positive width
         * @param height finite, positive height
         * @return this builder
         */
        public Builder size(float width, float height) { this.width = width; this.height = height; return this; }
        /**
         * Sets the area-light orientation in degrees. At zero rotation the rectangle faces +Z;
         * a pitch of +90 degrees points it downward.
         *
         * @param yaw rotation around the vertical axis
         * @param pitch rotation around the local horizontal axis
         * @return this builder
         */
        public Builder rotation(float yaw, float pitch) { this.yaw = yaw; this.pitch = pitch; return this; }
        /**
         * Sets whether an area light emits from both faces.
         *
         * @param value {@code true} to emit from both faces
         * @return this builder
         */
        public Builder twoSided(boolean value) { twoSided = value; return this; }
        /**
         * Sets the medium parameters used by volumetric lights. Values are checked when
         * {@link #build()} is called.
         *
         * @param density finite, nonnegative scattering/extinction per block
         * @param anisotropy Henyey-Greenstein anisotropy in {@code [-0.9, 0.9]}
         * @return this builder
         */
        public Builder medium(float density, float anisotropy) {
            this.density = density;
            this.anisotropy = anisotropy;
            return this;
        }

        /**
         * Creates an immutable light source from the current settings.
         *
         * @return the validated light source
         * @throws IllegalArgumentException if a setting is non-finite or outside its allowed range
         */
        public LightSource build() {
            return new LightSource(type, x, y, z, range, color, intensity, width, height,
                    yaw, pitch, twoSided, density, anisotropy);
        }
    }
}
