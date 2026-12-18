package cn.kycraft.lattice.testkit;

/** Provides read-only server-thread queries to a registered consumer adapter. */
public interface ServerReadView {
    /** Reads an immutable block snapshot on the current server tick. */
    BlockDataSnapshot getBlockData(BlockPos pos);

    /** Reads a registered domain snapshot using a strict JSON query value. */
    <T extends TestValue> T getDomainSnapshot(String adapterId, TestValue query);
}
