package cn.kycraft.lattice.rendering.lighting;

import java.util.Objects;

/**
 * Immutable light settings in their containing frame, independent of Minecraft and graphics APIs.
 *
 * <p>Use {@link #point(double, double, double)}, {@link #spot(double, double, double)}, {@link #area(double, double, double, float, float)}
 * or {@link #volumetric(double, double, double)} to start a builder. Coordinates are in blocks
 * (doubles), {@code range} is in blocks, and intensity is a relative artistic value rather than
 * a physical photometric unit. Color temperature is optional through
 * {@link LightColor#temperature(float)}. {@link LightFrame#world(LightSource)}
 * interprets positions as world coordinates; a transformed {@link LightFrame} interprets
 * them in its local space.</p>
 *
 * <pre>{@code
 * LightSource lamp = LightSource.point(0, 3, 0)
 *         .temperature(2700)
 *         .intensity(30)
 *         .range(14)
 *         .build();
 * }</pre>
 *
 * @param type point, rectangular area, volumetric or spot emitter
 * @param x X coordinate in the containing frame
 * @param y Y coordinate in the containing frame
 * @param z Z coordinate in the containing frame
 * @param range maximum influence radius in blocks
 * @param color linear RGB tint
 * @param intensity relative emission strength; zero disables the light
 * @param width emitting rectangle width in blocks (area lights only)
 * @param height emitting rectangle height in blocks (area lights only)
 * @param yaw local yaw in degrees
 * @param pitch local pitch in degrees, positive values point downward
 * @param twoSided whether an area light emits from both faces
 * @param density scattering/extinction per block for volumetric and spot lights
 * @param anisotropy Henyey-Greenstein scattering anisotropy in [-0.9, 0.9]
 * @param innerAngle half-angle of the fully lit spot in degrees
 * @param outerAngle half-angle of the spot cutoff in degrees
 * @param baseRadius spot aperture radius at the emitter in blocks; zero keeps the cone apex at
 *        the light position, positive values turn the cone into a truncated frustum
 * @param mask optional projected spot mask or volumetric density field
 * @param surfaceLighting whether a spot or volumetric light also shades surfaces; {@code false}
 *        restricts it to volumetric scattering
 * @param shadows whether the spot requests model shadows
 * @param gaussianBeam apply a soft radial spot profile and spread the near-source scattering peak
 * @param rainDensity scattering/extinction per block at full rain strength
 */
public record LightSource(Type type, double x, double y, double z, float range,
                          LightColor color, float intensity, float width, float height,
                          float yaw, float pitch, boolean twoSided, float density, float anisotropy,
                          float innerAngle, float outerAngle, float baseRadius, LightMask mask,
                          boolean surfaceLighting, boolean shadows, boolean gaussianBeam, float rainDensity) {
    /** Supported light shapes. */
    public enum Type {
        /** Omnidirectional emitter located at one point. */
        POINT,
        /** Rectangular emitter with an orientation and one or two emitting faces. */
        AREA,
        /** Point-shaped emitter that scatters light through a medium. */
        VOLUMETRIC,
        /** Directional cone with optional scattering and a projected mask. */
        SPOT
    }

    /** Creates a light with the standard cone profile and a constant medium in all weather. */
    public LightSource(Type type, double x, double y, double z, float range, LightColor color,
                       float intensity, float width, float height, float yaw, float pitch,
                       boolean twoSided, float density, float anisotropy, float innerAngle, float outerAngle,
                       float baseRadius, LightMask mask, boolean surfaceLighting, boolean shadows) {
        this(type, x, y, z, range, color, intensity, width, height, yaw, pitch, twoSided,
                density, anisotropy, innerAngle, outerAngle, baseRadius, mask, surfaceLighting, shadows, false, density);
    }

    /** Creates a shaped light with explicit shadow control; the aperture starts at a point apex and surfaces stay lit. */
    public LightSource(Type type, double x, double y, double z, float range, LightColor color,
                       float intensity, float width, float height, float yaw, float pitch,
                       boolean twoSided, float density, float anisotropy, float innerAngle, float outerAngle,
                       LightMask mask, boolean shadows) {
        this(type, x, y, z, range, color, intensity, width, height, yaw, pitch, twoSided,
                density, anisotropy, innerAngle, outerAngle, 0, mask, true, shadows);
    }

    /** Creates a shaped light with model shadows enabled for spotlights. */
    public LightSource(Type type, double x, double y, double z, float range, LightColor color,
                       float intensity, float width, float height, float yaw, float pitch,
                       boolean twoSided, float density, float anisotropy, float innerAngle, float outerAngle,
                       LightMask mask) {
        this(type, x, y, z, range, color, intensity, width, height, yaw, pitch, twoSided,
                density, anisotropy, innerAngle, outerAngle, 0, mask, true, type == Type.SPOT);
    }

    /** Creates an unmasked light with the default spot half-angles of 15 and 25 degrees. */
    public LightSource(Type type, double x, double y, double z, float range, LightColor color,
                       float intensity, float width, float height, float yaw, float pitch,
                       boolean twoSided, float density, float anisotropy) {
        this(type, x, y, z, range, color, intensity, width, height, yaw, pitch, twoSided,
                density, anisotropy, 15, 25, null);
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
        nonnegative(rainDensity, "rainDensity");
        if (gaussianBeam && type != Type.SPOT) throw new IllegalArgumentException("Gaussian beams require a spot");
        if (!(innerAngle >= 0 && innerAngle <= outerAngle && outerAngle > 0 && outerAngle < 90)) {
            throw new IllegalArgumentException("Expected 0 <= innerAngle <= outerAngle < 90 and outerAngle > 0");
        }
        nonnegative(baseRadius, "baseRadius");
        if (mask != null) {
            Type required = mask.projected() ? Type.SPOT : Type.VOLUMETRIC;
            if (type != required) throw new IllegalArgumentException("This light mask requires type " + required);
        }
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !Float.isFinite(anisotropy) || Math.abs(anisotropy) > .9f) {
            throw new IllegalArgumentException("Rotation must be finite; anisotropy must be in [-0.9, 0.9]");
        }
    }

    /**
     * Starts a point-light builder at a position in its containing frame.
     *
     * @param x X coordinate in the containing frame in blocks
     * @param y Y coordinate in the containing frame in blocks
     * @param z Z coordinate in the containing frame in blocks
     * @return a builder configured for a point light
     */
    public static Builder point(double x, double y, double z) {
        return new Builder(Type.POINT, x, y, z);
    }

    /**
     * Starts a spot facing +Z with 15°/25° half-angles. Set {@link Builder#rotation(float, float)}
     * to aim it and {@link Builder#medium(float, float)} to control the visible shaft (zero density
     * for surface lighting alone).
     *
     * @param x X coordinate in blocks
     * @param y Y coordinate in blocks
     * @param z Z coordinate in blocks
     * @return a spot-light builder
     */
    public static Builder spot(double x, double y, double z) {
        return new Builder(Type.SPOT, x, y, z);
    }

    /**
     * Starts a rectangular area-light builder at a position in its containing frame.
     *
     * @param x X coordinate in the containing frame in blocks
     * @param y Y coordinate in the containing frame in blocks
     * @param z Z coordinate in the containing frame in blocks
     * @param width emitting width in blocks
     * @param height emitting height in blocks
     * @return a builder configured for an area light
     */
    public static Builder area(double x, double y, double z, float width, float height) {
        return new Builder(Type.AREA, x, y, z).size(width, height);
    }

    /**
     * Starts a volumetric-light builder at a position in its containing frame.
     *
     * @param x X coordinate in the containing frame in blocks
     * @param y Y coordinate in the containing frame in blocks
     * @param z Z coordinate in the containing frame in blocks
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
        Builder builder = new Builder(type, x, y, z).range(range).color(color).intensity(intensity)
                .size(width, height).rotation(yaw, pitch).twoSided(twoSided).medium(density, anisotropy)
                .cone(innerAngle, outerAngle).baseRadius(baseRadius).mask(mask)
                .surfaceLighting(surfaceLighting).shadows(shadows).gaussianBeam(gaussianBeam);
        if (rainDensity != density) builder.rainDensity(rainDensity);
        return builder;
    }

    /** @return whether this source can scatter at any rain strength */
    public boolean hasVolume() {
        return (type == Type.VOLUMETRIC || type == Type.SPOT) && (density > 0 || rainDensity > 0);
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
        private float rainDensity = -1;
        private boolean gaussianBeam;
        private float anisotropy;
        private float innerAngle = 15;
        private float outerAngle = 25;
        private float baseRadius;
        private LightMask mask;
        private boolean surfaceLighting = true;
        private boolean shadows;

        private Builder(Type type, double x, double y, double z) {
            this.type = type;
            shadows = type == Type.SPOT;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /**
         * Sets the light's position in its containing frame.
         *
         * @param x X coordinate in the containing frame in blocks
         * @param y Y coordinate in the containing frame in blocks
         * @param z Z coordinate in the containing frame in blocks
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
         * Sets the light orientation in degrees. At zero rotation the light faces +Z,
         * a pitch of +90 degrees points it downward.
         *
         * @param yaw rotation around the vertical axis
         * @param pitch rotation around the local horizontal axis
         * @return this builder
         */
        public Builder rotation(float yaw, float pitch) { this.yaw = yaw; this.pitch = pitch; return this; }

        /**
         * Sets the spot half-angles in degrees. Equal angles produce a hard edge.
         *
         * @param inner full intensity up to this angle, from zero through {@code outer}
         * @param outer cutoff angle, strictly between zero and 90 degrees
         * @return this builder
         */
        public Builder cone(float inner, float outer) {
            innerAngle = inner;
            outerAngle = outer;
            return this;
        }

        /**
         * Sets the spot aperture radius at the emitter in blocks, turning the cone into a
         * truncated frustum that matches a lamp lens instead of collapsing to a point.
         *
         * @param value finite, nonnegative radius; validated when {@link #build()} is called
         * @return this builder
         */
        public Builder baseRadius(float value) { baseRadius = value; return this; }

        /**
         * Applies a Gaussian radial falloff to both the spot footprint and its visible beam.
         * The profile softens scattering over the first five blocks from the emitter.
         *
         * @param value enable the profile on a spot, or use the standard cone by passing false
         * @return this builder
         */
        public Builder gaussianBeam(boolean value) { gaussianBeam = value; return this; }

        /**
         * Sets the medium density at full rain strength. The renderer interpolates from the
         * density set by {@link #medium(float, float)}, which also serves as the default here.
         *
         * @param value finite nonnegative scattering/extinction per block
         * @return this builder
         * @throws IllegalArgumentException if the value is negative or non-finite
         */
        public Builder rainDensity(float value) {
            nonnegative(value, "rainDensity");
            rainDensity = value;
            return this;
        }

        /**
         * Sets whether a spot or volumetric light shades surfaces in addition to scattering.
         * Disable it for beams that should brighten only the air.
         *
         * @param value {@code true} to light surfaces (default), {@code false} for scatter-only
         * @return this builder
         */
        public Builder surfaceLighting(boolean value) { surfaceLighting = value; return this; }

        /**
         * Shapes both direct light and scattering in the local frame.
         *
         * @param value projected mask for a spot or density field for a volume, null to remove it
         * @return this builder
         */
        public Builder mask(LightMask value) { mask = value; return this; }

        /**
         * Requests two-sided model shadows on a spotlight. Enabled by default on spots.
         *
         * @param value whether to render model occlusion for this spot
         * @return this builder
         */
        public Builder shadows(boolean value) { shadows = value; return this; }

        /**
         * Sets whether an area light emits from both faces.
         *
         * @param value {@code true} to emit from both faces
         * @return this builder
         */
        public Builder twoSided(boolean value) { twoSided = value; return this; }
        /**
         * Sets the medium parameters used by volumetric and spot lights. Values are checked when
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
                    yaw, pitch, twoSided, density, anisotropy, innerAngle, outerAngle, baseRadius,
                    mask, surfaceLighting, shadows, gaussianBeam, rainDensity < 0 ? density : rainDensity);
        }
    }
}
