package cn.kycraft.lattice.shader;

/**
 * Typed GLSL {@code mat4} expression.
 */
public final class Mat4Expr extends ShaderExpression {
    Mat4Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.MAT4);
    }

    /**
     * Builds a GLSL matrix-times-column-vector multiplication.
     *
     * @param value column vector multiplied on the right
     * @return expression for the transformed vector
     * @throws NullPointerException if the vector is null
     */
    public Vec4Expr transform(Vec4Expr value) {
        return new Vec4Expr(binary(ShaderType.VEC4, "*", this, value));
    }

    /**
     * Builds a GLSL matrix product, with this matrix on the left.
     *
     * @param right right-hand matrix; when applied to a column vector, its transform comes first
     * @return expression for the composed matrix, not a componentwise product
     * @throws NullPointerException if the right-hand matrix is null
     */
    public Mat4Expr mul(Mat4Expr right) {
        return new Mat4Expr(binary(ShaderType.MAT4, "*", this, right));
    }
}
