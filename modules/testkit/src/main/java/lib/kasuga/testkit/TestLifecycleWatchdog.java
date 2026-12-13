package lib.kasuga.testkit;

import java.time.Duration;

/** Bounds one test lifecycle with a wall-clock watchdog independent of game ticks. */
public final class TestLifecycleWatchdog implements AutoCloseable {
    /** Sets the fixed prepare-through-cleanup wall-clock budget to ten minutes. */
    public static final Duration DEFAULT_BUDGET = Duration.ofSeconds(600);
    /** Sets the fixed cleanup grace period after the runner is interrupted. */
    public static final Duration CLEANUP_GRACE = Duration.ofSeconds(5);

    /** Creates a watchdog only through the start factory. */
    private TestLifecycleWatchdog() {
        throw new UnsupportedOperationException();
    }

    /** Starts a watchdog for the runner thread before test execution begins. */
    public static TestLifecycleWatchdog start(Thread runner) {
        throw new UnsupportedOperationException();
    }

    /** Marks the bounded test lifecycle as complete. */
    public void complete() {
        throw new UnsupportedOperationException();
    }

    /** Closes the watchdog after lifecycle completion. */
    @Override
    public void close() {
        throw new UnsupportedOperationException();
    }
}
