package cn.kycraft.lattice.shader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable declaration of one shader uniform exposed to runtime controls.
 *
 * <p>The declared name must match a scalar, vector, or matrix uniform in the program. Defaults
 * and values supplied by a control are checked against the component count, numeric type, and
 * inclusive range before they are accepted.
 *
 * @param name GLSL uniform identifier
 * @param description non-blank label or help text presented by the host
 * @param type shader-side value type and component count
 * @param range inclusive minimum and maximum accepted for every component
 * @param defaultValues immutable initial values in component order
 */
public record ShaderParameter(
        String name,
        String description,
        ShaderParameterType type,
        ShaderParameterRange range,
        List<Number> defaultValues
) {
    /**
     * Creates a validated declaration and copies the defaults list.
     *
     * @throws IllegalArgumentException if the name, description, component count, numeric range
     *         or defaults do not satisfy the GLSL uniform type; boolean ranges must be [0, 1]
     * @throws NullPointerException if a required argument or defaults entry is null
     */
    public ShaderParameter {
        ShaderNames.requireIdentifier(name);
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            throw new IllegalArgumentException("Shader parameter description cannot be blank");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(range, "range");
        validateRange(name, type, range);
        defaultValues = List.copyOf(defaultValues);
        if (defaultValues.size() != type.componentCount()) {
            throw new IllegalArgumentException("Shader parameter " + name + " requires "
                    + type.componentCount() + " default values");
        }
        validateValues(name, type, range, defaultValues);
        if (type == ShaderParameterType.BOOLEAN
                && (range.minimum() != 0.0 || range.maximum() != 1.0)) {
            throw new IllegalArgumentException("Boolean shader parameters require range [0, 1]");
        }
    }

    private static void validateRange(
            String name,
            ShaderParameterType type,
            ShaderParameterRange range
    ) {
        if (type.integral()) {
            if (range.minimum() != Math.rint(range.minimum())
                    || range.maximum() != Math.rint(range.maximum())) {
                throw new IllegalArgumentException("Shader parameter " + name
                        + " requires integer range endpoints");
            }
            if (range.minimum() < Integer.MIN_VALUE || range.maximum() > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Shader parameter " + name
                        + " range exceeds the signed 32-bit integer range");
            }
        } else if (!Float.isFinite((float) range.minimum())
                || !Float.isFinite((float) range.maximum())) {
            throw new IllegalArgumentException("Shader parameter " + name
                    + " range cannot be represented by 32-bit shader floats");
        }
    }

    /**
     * Starts a declaration for a scalar, vector, color, or matrix uniform.
     *
     * @param name GLSL uniform identifier
     * @param description non-blank label or help text
     * @param type shader value type
     * @return a builder requiring a range and defaults before {@link Builder#build()}
     */
    public static Builder builder(String name, String description, ShaderParameterType type) {
        return new Builder(name, description, type);
    }

    /**
     * Creates a floating-point parameter with one default and an inclusive range.
     *
     * @param name GLSL uniform identifier
     * @param description non-blank label or help text
     * @param defaultValue initial value
     * @param minimum inclusive lower bound
     * @param maximum inclusive upper bound
     * @return the validated parameter
     */
    public static ShaderParameter floatParameter(
            String name,
            String description,
            float defaultValue,
            float minimum,
            float maximum
    ) {
        return builder(name, description, ShaderParameterType.FLOAT)
                .range(minimum, maximum)
                .defaultValues(defaultValue)
                .build();
    }

    /**
     * Creates an integer parameter with one default and an inclusive integer range.
     *
     * @param name GLSL uniform identifier
     * @param description non-blank label or help text
     * @param defaultValue initial value
     * @param minimum inclusive lower bound
     * @param maximum inclusive upper bound
     * @return the validated parameter
     */
    public static ShaderParameter intParameter(
            String name,
            String description,
            int defaultValue,
            int minimum,
            int maximum
    ) {
        return builder(name, description, ShaderParameterType.INTEGER)
                .range(minimum, maximum)
                .defaultValues(defaultValue)
                .build();
    }

    /**
     * Creates a boolean parameter, represented by the shader range {@code [0, 1]}.
     *
     * @param name GLSL uniform identifier
     * @param description non-blank label or help text
     * @param defaultValue initial boolean value
     * @return the validated parameter
     */
    public static ShaderParameter booleanParameter(
            String name,
            String description,
            boolean defaultValue
    ) {
        return builder(name, description, ShaderParameterType.BOOLEAN)
                .range(0, 1)
                .defaultValues(defaultValue ? 1 : 0)
                .build();
    }

    /**
     * Validates values supplied by a runtime control.
     *
     * @param values component values in the order expected by {@link #type()}
     * @throws NullPointerException if the array is {@code null}
     * @throws IllegalArgumentException if the component count, numeric type, finite range, or bounds do not match
     */
    public void validate(double... values) {
        Objects.requireNonNull(values, "values");
        if (values.length != type.componentCount()) {
            throw new IllegalArgumentException("Shader parameter " + name + " requires "
                    + type.componentCount() + " values");
        }
        List<Number> boxed = new ArrayList<>(values.length);
        for (double value : values) boxed.add(value);
        validateValues(name, type, range, boxed);
    }

    private static void validateValues(
            String name,
            ShaderParameterType type,
            ShaderParameterRange range,
            List<Number> values
    ) {
        for (Number boxed : values) {
            Objects.requireNonNull(boxed, "defaultValues contains null");
            double value = boxed.doubleValue();
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Shader parameter " + name + " must be finite");
            }
            if (type.integral() && value != Math.rint(value)) {
                throw new IllegalArgumentException("Shader parameter " + name + " requires integer values");
            }
            if (type.integral() && (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)) {
                throw new IllegalArgumentException("Shader parameter " + name
                        + " exceeds the signed 32-bit integer range");
            }
            if (!type.integral() && !Float.isFinite((float) value)) {
                throw new IllegalArgumentException("Shader parameter " + name
                        + " cannot be represented by a 32-bit shader float");
            }
            boolean inRange = type.integral()
                    ? range.contains(value)
                    : (float) value >= (float) range.minimum() && (float) value <= (float) range.maximum();
            if (!inRange) {
                throw new IllegalArgumentException("Shader parameter " + name + " value " + value
                        + " is outside [" + range.minimum() + ", " + range.maximum() + "]");
            }
        }
    }

    public static final class Builder {
        private final String name;
        private final String description;
        private final ShaderParameterType type;
        private ShaderParameterRange range;
        private List<Number> defaultValues;

        private Builder(String name, String description, ShaderParameterType type) {
            this.name = name;
            this.description = description;
            this.type = Objects.requireNonNull(type, "type");
        }

        /**
         * Sets the inclusive bounds applied to every parameter component.
         *
         * @param minimum inclusive lower bound
         * @param maximum inclusive upper bound
         * @return this builder
         */
        public Builder range(double minimum, double maximum) {
            range = ShaderParameterRange.of(minimum, maximum);
            return this;
        }

        /**
         * Sets the initial value for each component in shader declaration order.
         *
         * @param values one value per component
         * @return this builder
         */
        public Builder defaultValues(Number... values) {
            Objects.requireNonNull(values, "values");
            defaultValues = List.of(values.clone());
            return this;
        }

        /**
         * Validates and creates the immutable parameter declaration.
         *
         * @return the completed parameter
         * @throws IllegalStateException if a range or default value has not been supplied
         * @throws IllegalArgumentException if the declaration or defaults are invalid
         */
        public ShaderParameter build() {
            if (range == null) throw new IllegalStateException("Shader parameter range is required");
            if (defaultValues == null) throw new IllegalStateException("Shader parameter default values are required");
            return new ShaderParameter(name, description, type, range, defaultValues);
        }
    }
}
