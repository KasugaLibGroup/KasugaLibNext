package cn.kycraft.lattice.shader;

import java.util.Objects;

/**
 * Typed reference to an assignable shader local or stage output.
 *
 * <p>Reading the handle yields an expression, not a computed Java value. Writing emits a
 * shader assignment in the current block of its owning builder.
 *
 * @param <T> Java wrapper type of the referenced shader expression
 */
public final class ShaderVariable<T extends ShaderExpression> {
    private final ShaderAssignmentOwner owner;
    private final T reference;

    ShaderVariable(ShaderAssignmentOwner owner, T reference) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.reference = Objects.requireNonNull(reference, "reference");
    }

    /**
     * Returns a reference expression that reads this variable when used by the shader.
     *
     * @return the same typed reference on each call
     */
    public T get() {
        return reference;
    }

    /**
     * Records a shader assignment in the owning builder's current block.
     *
     * @param value expression to evaluate and assign when the shader executes
     * @throws NullPointerException if the value is null
     * @throws IllegalStateException if the owning stage is already built
     */
    public void set(T value) {
        owner.assign(reference, Objects.requireNonNull(value, "value"));
    }
}

@FunctionalInterface
interface ShaderAssignmentOwner {
    void assign(ShaderExpression target, ShaderExpression value);
}
