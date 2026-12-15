package cn.kycraft.lattice.testkit;

/** Stores an immutable integer block coordinate. */
public record BlockPos(int x, int y, int z) {
    /** Returns the block X coordinate. */
    @Override
    public int x() {
        return x;
    }

    /** Returns the block Y coordinate. */
    @Override
    public int y() {
        return y;
    }

    /** Returns the block Z coordinate. */
    @Override
    public int z() {
        return z;
    }
}
