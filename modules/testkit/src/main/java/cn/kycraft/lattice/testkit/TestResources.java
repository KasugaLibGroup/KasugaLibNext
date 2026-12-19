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

    /**
     * Triggers a manual reload and waits for the reload future and loading overlay to finish within
     * the current step's budget.
     *
     * @throws TestFailure if the capability is missing, the call is outside a step, or the reload fails
     */
    @RequiresCapability(TestCapability.RESOURCE_RELOAD)
    public void reloadAndWait() {
        operations.reloadResources(stepBudget(TestCapability.RESOURCE_RELOAD));
    }

    /**
     * Triggers a reload using the smaller of the requested budget and the current step's budget.
     * The wait observes both that server-tick budget and a wall-clock limit of 250 milliseconds
     * per budgeted tick, with a floor of five seconds.
     *
     * @param timeoutTicks positive reload budget in server ticks
     * @throws IllegalArgumentException if {@code timeoutTicks} is nonpositive
     * @throws TestFailure if the capability is missing, the call is outside a step, or the reload fails
     */
    @RequiresCapability(TestCapability.RESOURCE_RELOAD)
    public void reloadAndWait(int timeoutTicks) {
        if (timeoutTicks <= 0) throw new IllegalArgumentException("timeoutTicks must be positive");
        int allowed = Math.min(timeoutTicks, stepBudget(TestCapability.RESOURCE_RELOAD));
        operations.reloadResources(allowed);
    }
}
