package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.Objects;

/** Provides managed logical-key, mouse-button, and camera input operations. */
public final class TestInput {
    private final TestContext context;
    private final GameOperations operations;
    TestInput(TestContext context, GameOperations operations) { this.context = Objects.requireNonNull(context); this.operations = Objects.requireNonNull(operations); }
    private int budget(TestCapability... capabilities) { context.capabilityGuard().require(capabilities); context.ensureOpen();
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return context.currentStepTimeoutTicks(); }
    private static void requireTicks(int ticks) { if (ticks <= 0) throw new IllegalArgumentException("ticks must be positive"); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void tap(LogicalKey key) { operations.tap(Objects.requireNonNull(key), budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(LogicalKey key, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(key), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(LogicalKey key) { operations.release(Objects.requireNonNull(key), budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void click(MouseButton button) { operations.click(Objects.requireNonNull(button), budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(MouseButton button, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(button), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(MouseButton button) { operations.release(Objects.requireNonNull(button), budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void moveMouse(int dxPixels, int dyPixels) { operations.moveMouse(dxPixels, dyPixels, budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void tap(LogicalBinding binding) { operations.tap(Objects.requireNonNull(binding), budget(TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK}) public void hold(LogicalBinding binding, int ticks) { requireTicks(ticks); operations.hold(Objects.requireNonNull(binding), ticks, budget(TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK)); }
    @RequiresCapability(TestCapability.CLIENT_INPUT) public void release(LogicalBinding binding) { operations.release(Objects.requireNonNull(binding), budget(TestCapability.CLIENT_INPUT)); }
}
