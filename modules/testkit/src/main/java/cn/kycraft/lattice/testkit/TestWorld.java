package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Provides read-only world queries and bounded world operations to a test. */
public final class TestWorld {
    private final TestContext context;
    private final GameOperations operations;
    TestWorld(TestContext context, GameOperations operations) { this.context = Objects.requireNonNull(context); this.operations = Objects.requireNonNull(operations); }
    private int budget(TestCapability... capabilities) { context.capabilityGuard().require(capabilities); context.ensureOpen();
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return context.currentStepTimeoutTicks(); }
    /** Validates and returns the preloaded isolated fixture reference. */
    @RequiresCapability(TestCapability.SAVE_LOADING) public SaveRef loadFromSave(SaveRef save) { context.capabilityGuard().require(TestCapability.SAVE_LOADING); context.ensureOpen(); return operations.loadFromSave(Objects.requireNonNull(save)); }
    /** Reads the canonical block snapshot through the built-in server adapter and tick boundary. */
    @RequiresCapability(TestCapability.SERVER_READ) public BlockDataSnapshot getBlockData(BlockPos pos) {
        Objects.requireNonNull(pos);
        return onServerRead(ServerReadQuery.<BlockDataSnapshot>domain("testkit.block", Map.of("x", pos.x(), "y", pos.y(), "z", pos.z())), budget(TestCapability.SERVER_READ));
    }
    /** Runs a typed read query on the integrated server tick boundary. */
    @RequiresCapability(TestCapability.SERVER_READ) public <T extends TestValue> T onServerRead(ServerReadQuery<T> query, int timeoutTicks) {
        Objects.requireNonNull(query); context.capabilityGuard().require(TestCapability.SERVER_READ); context.ensureOpen();
        if (timeoutTicks <= 0) throw new IllegalArgumentException("timeoutTicks must be positive");
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return operations.serverRead(query, Math.min(timeoutTicks, context.currentStepTimeoutTicks()));
    }
    /** Waits for one managed server tick to complete. */
    @RequiresCapability(TestCapability.WORLD_TICK) public void tick() { operations.serverTick(budget(TestCapability.WORLD_TICK)); }
    /** Returns immutable references created from matching server-side entities. */
    @RequiresCapability(TestCapability.SERVER_READ) public List<EntityRef> entities(EntityQuery query) { return List.copyOf(operations.entities(Objects.requireNonNull(query), budget(TestCapability.SERVER_READ))); }
    /** Returns the nearest matching entity within the radius when one exists. */
    @RequiresCapability(TestCapability.SERVER_READ) public Optional<EntityRef> nearest(String typeId, double radius) {
        if (typeId == null || typeId.isBlank()) throw new IllegalArgumentException("typeId must not be blank");
        if (!(radius >= 0) || !Double.isFinite(radius)) throw new IllegalArgumentException("radius must be finite and non-negative");
        return operations.nearest(typeId, radius, budget(TestCapability.SERVER_READ));
    }
}
