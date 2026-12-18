package cn.kycraft.lattice.shader;

/** Typed GLSL {@code mat3} expression. */
public final class Mat3Expr extends ShaderExpression {
    Mat3Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.MAT3);
    }

    /**
     * Builds a GLSL matrix-times-column-vector multiplication.
     *
     * @param value column vector multiplied on the right
     * @return expression for the transformed vector
     * @throws NullPointerException if the vector is null
     */
    public Vec3Expr transform(Vec3Expr value) {
        return new Vec3Expr(binary(ShaderType.VEC3, "*", this, value));
    }

    /**
     * Builds a GLSL matrix product, with this matrix on the left.
     *
     * @param right right-hand matrix; when applied to a column vector, its transform comes first
     * @return expression for the composed matrix, not a componentwise product
     * @throws NullPointerException if the right-hand matrix is null
     */
    public Mat3Expr mul(Mat3Expr right) {
        return new Mat3Expr(binary(type(), "*", this, right));
    }
}
