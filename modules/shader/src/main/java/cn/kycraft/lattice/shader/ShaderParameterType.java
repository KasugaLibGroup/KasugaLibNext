package cn.kycraft.lattice.shader;

/** User-facing value kinds supported by an exposed shader parameter. */
public enum ShaderParameterType {
    /** One floating-point component. */
    FLOAT(ShaderType.FLOAT, 1, false),
    /** One signed 32-bit integer component. */
    INTEGER(ShaderType.INT, 1, true),
    /** One boolean component represented by the integer range zero to one. */
    BOOLEAN(ShaderType.BOOL, 1, true),
    /** Two floating-point components. */
    VEC2(ShaderType.VEC2, 2, false),
    /** Three floating-point components. */
    VEC3(ShaderType.VEC3, 3, false),
    /** Four floating-point components. */
    VEC4(ShaderType.VEC4, 4, false),
    /** Three-component color value stored in a {@code vec3} uniform. */
    COLOR_RGB(ShaderType.VEC3, 3, false),
    /** Four-component color value stored in a {@code vec4} uniform. */
    COLOR_RGBA(ShaderType.VEC4, 4, false),
    /** Four floating-point matrix components. */
    MAT2(ShaderType.MAT2, 4, false),
    /** Nine floating-point matrix components. */
    MAT3(ShaderType.MAT3, 9, false),
    /** Sixteen floating-point matrix components. */
    MAT4(ShaderType.MAT4, 16, false);

    private final ShaderType shaderType;
    private final int componentCount;
    private final boolean integral;

    ShaderParameterType(ShaderType shaderType, int componentCount, boolean integral) {
        this.shaderType = shaderType;
        this.componentCount = componentCount;
        this.integral = integral;
    }

    /** Returns the corresponding GLSL value type. */
    public ShaderType shaderType() {
        return shaderType;
    }

    /** Returns the number of values required for this parameter type. */
    public int componentCount() {
        return componentCount;
    }

    /** Returns whether values must be integral rather than floating point. */
    public boolean integral() {
        return integral;
    }
}
