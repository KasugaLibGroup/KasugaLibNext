package cn.kycraft.lattice.testkit;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Bounds one test lifecycle with a wall-clock watchdog independent of game ticks. */
public final class TestLifecycleWatchdog implements AutoCloseable {
    /** Sets the fixed prepare-through-cleanup wall-clock budget to ten minutes. */
    public static final Duration DEFAULT_BUDGET = Duration.ofSeconds(600);
    /** Sets the fixed cleanup grace period after the runner is interrupted. */
    public static final Duration CLEANUP_GRACE = Duration.ofSeconds(5);
    private static final ConcurrentMap<Thread, TestLifecycleWatchdog> ACTIVE = new ConcurrentHashMap<>();
    private final Thread runner;
    private final Duration budget;
    private final Runnable onTimeout;
    private final CountDownLatch stopped = new CountDownLatch(1);
    private final AtomicBoolean completed = new AtomicBoolean();
    private final AtomicBoolean expired = new AtomicBoolean();
    private final Thread watchdogThread;

    /** Creates a watchdog only through the start factory. */
    private TestLifecycleWatchdog(Thread runner, Duration budget, Runnable onTimeout) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.onTimeout = Objects.requireNonNull(onTimeout, "onTimeout");
        if (budget.isNegative() || budget.isZero()) throw new IllegalArgumentException("budget must be positive");
        this.watchdogThread = new Thread(this::watch, "lattice-testkit-lifecycle-watchdog");
        this.watchdogThread.setDaemon(true);
        ACTIVE.put(runner, this);
        this.watchdogThread.start();
    }

    /** Starts a watchdog for the runner thread before test execution begins. */
    public static TestLifecycleWatchdog start(Thread runner) {
        return new TestLifecycleWatchdog(runner, DEFAULT_BUDGET, () -> {
            System.err.println("TEST_FAIL phase=watchdog error=TEST_LIFECYCLE_TIMEOUT: 600 second wall-clock budget exceeded");
            System.err.flush();
        });
    }

    static TestLifecycleWatchdog start(Thread runner, Duration budget, Runnable onTimeout) {
        return new TestLifecycleWatchdog(runner, budget, onTimeout);
    }

    /** Marks the bounded test lifecycle as complete. */
    public void complete() {
        if (completed.compareAndSet(false, true)) {
            ACTIVE.remove(runner, this);
            stopped.countDown();
            watchdogThread.interrupt();
        }
    }

    /** Closes the watchdog after lifecycle completion. */
    @Override
    public void close() {
        complete();
    }

    boolean expired() { return expired.get(); }

    static boolean expiredFor(Thread thread) {
        TestLifecycleWatchdog watchdog = ACTIVE.get(thread);
        return watchdog != null && watchdog.expired();
    }
    private void watch() {
        try {
            if (stopped.await(budget.toNanos(), TimeUnit.NANOSECONDS)) return;
            if (completed.get()) return;
            expired.set(true);
            runner.interrupt();
            try { onTimeout.run(); } catch (Throwable ignored) { }
            long deadline = System.nanoTime() + CLEANUP_GRACE.toNanos();
            while (runner.isAlive() && System.nanoTime() < deadline) {
                try { runner.join(Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))); }
                catch (InterruptedException ignored) { }
            }
            if (runner.isAlive()) Runtime.getRuntime().halt(124);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
