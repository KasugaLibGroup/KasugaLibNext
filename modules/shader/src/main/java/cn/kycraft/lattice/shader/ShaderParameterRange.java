package cn.kycraft.lattice.shader;

/**
 * Inclusive numeric range applied independently to every component of an exposed parameter.
 *
 * @param minimum inclusive lower bound
 * @param maximum inclusive upper bound
 */
public record ShaderParameterRange(double minimum, double maximum) {
    public ShaderParameterRange {
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum)) {
            throw new IllegalArgumentException("Shader parameter range must be finite");
        }
        if (minimum > maximum) {
            throw new IllegalArgumentException("Shader parameter minimum exceeds maximum");
        }
    }

    /** Creates a range after checking that both finite bounds are ordered. */
    public static ShaderParameterRange of(double minimum, double maximum) {
        return new ShaderParameterRange(minimum, maximum);
    }

    /** Returns whether {@code value} lies within both inclusive bounds. */
    public boolean contains(double value) {
        return value >= minimum && value <= maximum;
    }
}
