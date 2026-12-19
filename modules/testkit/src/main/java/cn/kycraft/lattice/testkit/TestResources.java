package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;

import java.util.Objects;

/** Triggers client resource reloads and waits for the loading overlay to clear. */
public final class TestResources {
    private final TestContext context;
    private final GameOperations operations;

    TestResources(TestContext context, GameOperations operations) {
        this.context = Objects.requireNonNull(context);
        this.operations = Objects.requireNonNull(operations);
    }

    private int stepBudget(TestCapability... capabilities) {
        context.capabilityGuard().require(capabilities);
        context.ensureOpen();
        if (context.currentStepId() == null) {
            throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        }
        return context.currentStepTimeoutTicks();
    }

    /** Triggers a manual reload and blocks until the reload future completes and the overlay clears. */
    @RequiresCapability(TestCapability.RESOURCE_RELOAD)
    public void reloadAndWait() {
        operations.reloadResources(stepBudget(TestCapability.RESOURCE_RELOAD));
    }

    /**
     * Same as {@link #reloadAndWait()} but capped to {@code timeoutTicks}. Both the tick budget
     * (server ticks) and wall clock {@code max(5s, timeoutTicks * 250ms)} apply; a reload usually
     * needs one or two seconds plus the overlay fade, so pass a generous budget.
     */
    @RequiresCapability(TestCapability.RESOURCE_RELOAD)
    public void reloadAndWait(int timeoutTicks) {
        if (timeoutTicks <= 0) throw new IllegalArgumentException("timeoutTicks must be positive");
        int allowed = Math.min(timeoutTicks, stepBudget(TestCapability.RESOURCE_RELOAD));
        operations.reloadResources(allowed);
    }
}
