package cn.kycraft.lattice.testkit;

/** Represents a test action executed and recorded by a step. */
@FunctionalInterface
public interface TestAction<T> {
    /** Runs the action and returns its result. */
    T run() throws Exception;
}
