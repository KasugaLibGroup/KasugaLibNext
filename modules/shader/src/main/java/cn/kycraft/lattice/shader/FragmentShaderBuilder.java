package cn.kycraft.lattice.shader;

import java.util.Objects;

/** Imperative Java DSL that directly records a typed fragment-shader IR. */
public final class FragmentShaderBuilder extends ShaderStageBuilder {
    private static final String TEX_COORD = "texCoord";
    private static final String FRAGMENT_COLOR = "fragColor";

    private final Vec2Expr texCoord;
    private final Vec4Expr fragmentColor;
    private boolean wroteFragmentColor;

    FragmentShaderBuilder(boolean fullscreen) {
        texCoord = fullscreen ? inputVec2(TEX_COORD) : null;
        fragmentColor = output(FRAGMENT_COLOR, ShaderType.VEC4, Vec4Expr::new).get();
    }

    /**
     * Returns the built-in texture coordinate for a {@link ShaderProgram#fullscreen fullscreen program}.
     *
     * @return shader reference to the built-in two-component texture coordinate
     * @throws IllegalStateException if this is a graphics fragment stage with custom inputs
     */
    public Vec2Expr texCoord() {
        if (texCoord == null) {
            throw new IllegalStateException("Graphics fragment shaders must declare their own stage inputs");
        }
        return texCoord;
    }

    /**
     * Records a write to the stage's {@code fragColor} output.
     *
     * <p>The builder checks that a write was recorded, not that it executes on all branches.
     *
     * @param value four-component color expression
     * @throws NullPointerException if the value is null
     * @throws IllegalStateException if the stage is already built
     */
    public void fragmentColor(Vec4Expr value) {
        assign(fragmentColor, Objects.requireNonNull(value, "value"));
        wroteFragmentColor = true;
    }

    ShaderModule build() {
        ensureOpen();
        if (!wroteFragmentColor) {
            throw new IllegalStateException("A fragment shader must write fragColor");
        }
        return finish();
    }
}
