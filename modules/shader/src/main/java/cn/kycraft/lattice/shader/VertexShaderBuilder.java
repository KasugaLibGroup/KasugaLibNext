package cn.kycraft.lattice.shader;

import java.util.Objects;

/** Imperative Java DSL for a graphics program's vertex stage. */
public final class VertexShaderBuilder extends ShaderStageBuilder {
    private final Vec4Expr position = new Vec4Expr(
            new ShaderIr.BuiltinReference(ShaderType.VEC4, ShaderIr.Builtin.GL_POSITION)
    );
    private boolean wrotePosition;

    VertexShaderBuilder() {
    }

    /**
     * Records a write to GLSL's required {@code gl_Position} output.
     *
     * <p>The builder checks that the stage records a write, not that every control-flow path
     * executes one. Ensure the generated shader writes a position on all relevant paths.
     *
     * @param value clip-space position expression
     * @throws NullPointerException if the value is null
     * @throws IllegalStateException if the stage is already built
     */
    public void position(Vec4Expr value) {
        assign(position, Objects.requireNonNull(value, "value"));
        wrotePosition = true;
    }

    /**
     * Declares a Float vertex output without assigning it.
     *
     * @param name new stage identifier; a fragment input can read it by matching name and type
     * @return typed handle that records writes in the current vertex block
     * @throws NullPointerException if the name is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public ShaderVariable<FloatExpr> outputFloat(String name) {
        return output(name, ShaderType.FLOAT, FloatExpr::new);
    }

    /**
     * Declares a Vec2 vertex output without assigning it.
     *
     * @param name new stage identifier; a fragment input can read it by matching name and type
     * @return typed handle that records writes in the current vertex block
     * @throws NullPointerException if the name is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public ShaderVariable<Vec2Expr> outputVec2(String name) {
        return output(name, ShaderType.VEC2, Vec2Expr::new);
    }

    /**
     * Declares a Vec3 vertex output without assigning it.
     *
     * @param name new stage identifier; a fragment input can read it by matching name and type
     * @return typed handle that records writes in the current vertex block
     * @throws NullPointerException if the name is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public ShaderVariable<Vec3Expr> outputVec3(String name) {
        return output(name, ShaderType.VEC3, Vec3Expr::new);
    }

    /**
     * Declares a Vec4 vertex output without assigning it.
     *
     * @param name new stage identifier; a fragment input can read it by matching name and type
     * @return typed handle that records writes in the current vertex block
     * @throws NullPointerException if the name is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public ShaderVariable<Vec4Expr> outputVec4(String name) {
        return output(name, ShaderType.VEC4, Vec4Expr::new);
    }

    /**
     * Declares a vertex output and records an assignment in the current block.
     * <p>To assign the same output along multiple branches, declare it once and retain its handle.
     *
     * @param name new stage identifier for the output
     * @param value expression assigned when the shader reaches this statement
     * @throws NullPointerException if the name or value is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public void outputFloat(String name, FloatExpr value) {
        outputFloat(name).set(value);
    }

    /**
     * Declares a vertex output and records an assignment in the current block.
     * <p>To assign the same output along multiple branches, declare it once and retain its handle.
     *
     * @param name new stage identifier for the output
     * @param value expression assigned when the shader reaches this statement
     * @throws NullPointerException if the name or value is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public void outputVec2(String name, Vec2Expr value) {
        outputVec2(name).set(value);
    }

    /**
     * Declares a vertex output and records an assignment in the current block.
     * <p>To assign the same output along multiple branches, declare it once and retain its handle.
     *
     * @param name new stage identifier for the output
     * @param value expression assigned when the shader reaches this statement
     * @throws NullPointerException if the name or value is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public void outputVec3(String name, Vec3Expr value) {
        outputVec3(name).set(value);
    }

    /**
     * Declares a vertex output and records an assignment in the current block.
     * <p>To assign the same output along multiple branches, declare it once and retain its handle.
     *
     * @param name new stage identifier for the output
     * @param value expression assigned when the shader reaches this statement
     * @throws NullPointerException if the name or value is null
     * @throws IllegalArgumentException if the identifier is invalid or already used
     * @throws IllegalStateException if the stage is already built
     */
    public void outputVec4(String name, Vec4Expr value) {
        outputVec4(name).set(value);
    }

    ShaderModule build() {
        ensureOpen();
        if (!wrotePosition) throw new IllegalStateException("A vertex shader must write gl_Position");
        return finish();
    }
}
