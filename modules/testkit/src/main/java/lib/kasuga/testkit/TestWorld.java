package lib.kasuga.testkit;

import java.util.List;
import java.util.Optional;

/** Provides read-only world queries and bounded world operations to a test. */
public final class TestWorld {
    /** Creates a lazy facade owned by the test executor. */
    TestWorld() {
        throw new UnsupportedOperationException();
    }

    /** Validates and returns the preloaded isolated fixture reference. */
    @RequiresCapability(TestCapability.SAVE_LOADING)
    public SaveRef loadFromSave(SaveRef save) {
        throw new UnsupportedOperationException();
    }

    /** Reads an immutable block snapshot through the server tick boundary. */
    @RequiresCapability(TestCapability.SERVER_READ)
    public BlockDataSnapshot getBlockData(BlockPos pos) {
        throw new UnsupportedOperationException();
    }

    /** Runs a typed read query on the integrated server tick boundary. */
    @RequiresCapability(TestCapability.SERVER_READ)
    public <T extends TestValue> T onServerRead(ServerReadQuery<T> query, int timeoutTicks) {
        throw new UnsupportedOperationException();
    }

    /** Waits for one managed server tick to complete. */
    @RequiresCapability(TestCapability.WORLD_TICK)
    public void tick() {
        throw new UnsupportedOperationException();
    }

    /** Returns an immutable snapshot list of entities matching the query. */
    @RequiresCapability(TestCapability.SERVER_READ)
    public List<EntityRef> entities(EntityQuery query) {
        throw new UnsupportedOperationException();
    }

    /** Returns the nearest matching entity within the radius when one exists. */
    @RequiresCapability(TestCapability.SERVER_READ)
    public Optional<EntityRef> nearest(String typeId, double radius) {
        throw new UnsupportedOperationException();
    }
}
