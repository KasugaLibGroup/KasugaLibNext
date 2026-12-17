package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;

import java.util.Objects;

/**
 * Optional Iris shader controls. Iris is not on the test runtime by default
 * ({@code -PlatticeRendererMods=true} enables it); when it is absent, {@link #state()} reports
 * {@code available = false} and {@link #setEnabled(boolean)} fails with {@code SHADERS_UNAVAILABLE}.
 */
public final class TestShaders {
    private final TestContext context;
    private final GameOperations operations;
    private Boolean originalEnabled;

    TestShaders(TestContext context, GameOperations operations) {
        this.context = Objects.requireNonNull(context);
        this.operations = Objects.requireNonNull(operations);
    }

    private int budget(TestCapability... capabilities) {
        context.capabilityGuard().require(capabilities);
        context.ensureOpen();
        if (context.currentStepId() == null) {
            throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        }
        return context.currentStepTimeoutTicks();
    }

    /** Observes whether Iris is loaded, whether shaders are enabled, and the current pack name. */
    @RequiresCapability(TestCapability.SHADERS)
    public ShaderState state() {
        return operations.shaderState(budget(TestCapability.SHADERS));
    }

    /** Enables or disables Iris shaders. Fails clearly when Iris is not present in this runtime. */
    @RequiresCapability(TestCapability.SHADERS)
    public void setEnabled(boolean enabled) {
        int budgetTicks = budget(TestCapability.SHADERS);
        ShaderState current = operations.shaderState(budgetTicks);
        if (!current.available()) {
            throw new TestFailure(context.testId(), context.currentStepId(), null,
                    TestValue.of(current.toJsonValue()), null,
                    "SHADERS_UNAVAILABLE: Iris is not loaded in this test runtime; "
                            + "run with -PlatticeRendererMods=true and Iris/Sodium on the test runtime classpath");
        }
        if (originalEnabled == null) originalEnabled = current.enabled();
        operations.setShadersEnabled(enabled, budgetTicks);
    }

    /** Restores the shader enabled value captured on the first {@link #setEnabled(boolean)}. */
    @RequiresCapability(TestCapability.SHADERS)
    public void restore() {
        if (originalEnabled == null) return;
        int budgetTicks = budget(TestCapability.SHADERS);
        boolean target = originalEnabled;
        originalEnabled = null;
        operations.setShadersEnabled(target, budgetTicks);
    }
}
