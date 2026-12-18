package cn.kycraft.lattice.shader;

/**
 * Reference to a declared GLSL float array.
 * <p>Indexing creates an expression; it does not read the array on the Java side.
 */
public final class FloatArrayExpr extends ShaderExpression {
    private final int length;

    FloatArrayExpr(ShaderIr.Expression expression, int length) {
        super(expression, ShaderType.FLOAT);
        if (length <= 1) throw new IllegalArgumentException("Array length must be greater than one");
        this.length = length;
    }

    /**
     * Returns the array size recorded at declaration.
     *
     * @return declared element count
     */
    public int length() {
        return length;
    }

    /**
     * Builds a shader expression for an element at a zero-based index.
     * <p>No bounds check or clamp is inserted. Keep the index in the declared range.
     *
     * @param index shader-side integer index expression
     * @return float expression for the selected element
     * @throws NullPointerException if the index is null
     */
    public FloatExpr get(IntExpr index) {
        return new FloatExpr(new ShaderIr.Index(ShaderType.FLOAT, ir(), index.ir()));
    }
}
