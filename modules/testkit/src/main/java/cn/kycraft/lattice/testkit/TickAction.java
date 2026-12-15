package cn.kycraft.lattice.testkit;

/** Represents one callback invocation on a target game tick. */
@FunctionalInterface
public interface TickAction {
    /** Runs one tick callback. */
    void run() throws Exception;
}
