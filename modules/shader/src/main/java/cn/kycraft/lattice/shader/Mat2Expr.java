package cn.kycraft.lattice.shader;

/** Typed GLSL {@code mat2} expression. */
public final class Mat2Expr extends ShaderExpression {
    Mat2Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.MAT2);
    }

    /**
     * Builds a GLSL matrix-times-column-vector multiplication.
     *
     * @param value column vector multiplied on the right
     * @return expression for the transformed vector
     * @throws NullPointerException if the vector is null
     */
    public Vec2Expr transform(Vec2Expr value) {
        return new Vec2Expr(binary(ShaderType.VEC2, "*", this, value));
    }

    /**
     * Builds a GLSL matrix product, with this matrix on the left.
     *
     * @param right right-hand matrix; when applied to a column vector, its transform comes first
     * @return expression for the composed matrix, not a componentwise product
     * @throws NullPointerException if the right-hand matrix is null
     */
    public Mat2Expr mul(Mat2Expr right) {
        return new Mat2Expr(binary(type(), "*", this, right));
    }
}
