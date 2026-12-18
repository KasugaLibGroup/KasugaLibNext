package cn.kycraft.lattice.shader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Collects the bodies for one {@link ShaderStageBuilder#switchOn shader switch}.
 *
 * <p>Use this builder during the switch-definition callback. Invoking each case method runs
 * its Java body immediately to record shader statements. Once the switch has been recorded,
 * the builder no longer accepts cases.
 */
public final class ShaderSwitchBuilder {
    private final Function<Runnable, ShaderIr.Block> capture;
    private final List<ShaderIr.SwitchCase> cases = new ArrayList<>();
    private final Set<Integer> labels = new HashSet<>();
    private ShaderIr.Block defaultBlock;
    private boolean closed;

    ShaderSwitchBuilder(Function<Runnable, ShaderIr.Block> capture) {
        this.capture = Objects.requireNonNull(capture, "capture");
    }

    /**
     * Appends a case with a unique integer label and no implicit break.
     *
     * @param label GLSL case constant, distinct from earlier labels in this switch
     * @param body callback that records statements for this case
     * @return this builder
     * @throws IllegalArgumentException if the label is already registered
     * @throws NullPointerException if the callback is null
     * @throws IllegalStateException if the switch builder is closed
     */
    public ShaderSwitchBuilder caseOf(int label, Runnable body) {
        ensureOpen();
        if (!labels.add(label)) {
            throw new IllegalArgumentException("Duplicate shader switch case: " + label);
        }
        cases.add(new ShaderIr.SwitchCase(label, capture.apply(Objects.requireNonNull(body, "body"))));
        return this;
    }

    /**
     * Records the optional default branch, emitted after all numbered cases.
     *
     * @param body callback that records the default statements
     * @return this builder
     * @throws NullPointerException if the callback is null
     * @throws IllegalStateException if a default already exists or the switch builder is closed
     */
    public ShaderSwitchBuilder defaultCase(Runnable body) {
        ensureOpen();
        if (defaultBlock != null) throw new IllegalStateException("Shader switch already has a default case");
        defaultBlock = capture.apply(Objects.requireNonNull(body, "body"));
        return this;
    }

    ShaderIr.SwitchStatement finish(ShaderIr.Expression selector) {
        ensureOpen();
        closed = true;
        if (cases.isEmpty() && defaultBlock == null) {
            throw new IllegalStateException("Shader switch must declare at least one case");
        }
        return new ShaderIr.SwitchStatement(selector, cases, defaultBlock);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Shader switch builder is closed");
    }
}
