package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.ExecutionSink;
import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.report.ReportModels;

import java.time.Instant;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;

/** Executes one test instance, tracks steps, and bounds cleanup independently. */
public final class TestCaseExecutor implements ExecutionSink, LatticeTestCase.StepSink {
    private static final long CLEANUP_BUDGET_MILLIS = 5000;
    private static final ScheduledExecutorService CLEANUP_DEADLINES = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "lattice-testkit-cleanup-deadlines"); t.setDaemon(true); return t; });
    private final String testId;
    private final ExecutionEnvironment backend;
    private final Set<TestCapability> declared;
    private final Set<TestCapability> supplied;
    private final GameOperations operations;
    private final long cleanupBudgetMillis;
    private final List<ReportModels.Step> steps = new ArrayList<>();
    private final List<ReportModels.Screenshot> screenshots = new ArrayList<>();
    private final List<ReportModels.Note> notes = new ArrayList<>();
    private volatile MutableStep active;
    private volatile ReportModels.Failure failure;
    private volatile ReportModels.FailurePhase failurePhase;
    private volatile ReportModels.CleanupStatus cleanupStatus = ReportModels.CleanupStatus.NOT_STARTED;
    private volatile long randomSeed;
    private volatile TestContext context;

    public TestCaseExecutor(String testId, ExecutionEnvironment backend, Set<TestCapability> declared,
                            Set<TestCapability> supplied, GameOperations operations, long randomSeed) {
        this(testId, backend, declared, supplied, operations, randomSeed, CLEANUP_BUDGET_MILLIS);
    }

    TestCaseExecutor(String testId, ExecutionEnvironment backend, Set<TestCapability> declared,
                     Set<TestCapability> supplied, GameOperations operations, long randomSeed, long cleanupBudgetMillis) {
        if (cleanupBudgetMillis <= 0) throw new IllegalArgumentException("cleanup budget must be positive");
        this.testId = testId; this.backend = backend; this.declared = Set.copyOf(declared); this.supplied = Set.copyOf(supplied);
        this.operations = operations; this.randomSeed = randomSeed; this.cleanupBudgetMillis = cleanupBudgetMillis;
    }

    public void execute(LatticeTestCase test, Optional<SaveRef> fixture) {
        context = new TestContext(testId, backend, declared, supplied, System.out::println,
                (key, value) -> note(null, "TEST_NOTE", key + "=" + value, List.of()),
                evidence -> { }, fixture, randomSeed);
        test.bind(context, operations, this);
        boolean lifecycleStarted = false;
        try {
            failurePhase = ReportModels.FailurePhase.PREPARE;
            lifecycleStarted = true;
            test.invokePrepare();
            failurePhase = ReportModels.FailurePhase.EXECUTE;
            test.invokeExecute();
        } catch (Throwable thrown) {
            fail(lifecycleStarted ? failurePhase : ReportModels.FailurePhase.PREPARE, thrown);
        } finally {
            captureFirstFailedStep();
            cleanupStatus = ReportModels.CleanupStatus.INCOMPLETE;
            Throwable cleanupFailure = boundedCleanup(test);
            if (cleanupFailure == null) cleanupStatus = ReportModels.CleanupStatus.COMPLETED;
            else {
                cleanupStatus = cleanupFailure instanceof CleanupTimedOut ? ReportModels.CleanupStatus.INCOMPLETE : ReportModels.CleanupStatus.FAILED;
                cleanupFailure(cleanupFailure);
            }
            test.unbind();
        }
        if (failure == null && steps.isEmpty()) fail(ReportModels.FailurePhase.EXECUTE, new TestFailure("EMPTY_TEST: a passing execution must contain at least one step"));
    }

    private Throwable boundedCleanup(LatticeTestCase test) {
        if (context == null) return null;
        Thread runner = Thread.currentThread();
        AtomicBoolean cleanupReturned = new AtomicBoolean();
        AtomicBoolean timedOut = new AtomicBoolean();
        AtomicReference<ScheduledFuture<?>> hardStop = new AtomicReference<>();
        long abortGraceMillis = Math.min(100L, Math.max(1L, cleanupBudgetMillis / 10));
        ScheduledFuture<?> deadline = CLEANUP_DEADLINES.schedule(() -> {
            if (!cleanupReturned.get() && timedOut.compareAndSet(false, true)) {
                runner.interrupt();
                hardStop.set(CLEANUP_DEADLINES.schedule(() -> {
                    if (!cleanupReturned.get()) Runtime.getRuntime().halt(124);
                }, abortGraceMillis, TimeUnit.MILLISECONDS));
            }
        }, Math.max(1L, cleanupBudgetMillis - abortGraceMillis), TimeUnit.MILLISECONDS);
        Thread.interrupted(); // A prior timeout must not prevent cleanup from responding to its own bounded interrupt.
        Throwable result = null;
        try { test.invokeCleanup(); }
        catch (Throwable failure) { result = failure; }
        finally {
            cleanupReturned.set(true);
            deadline.cancel(false);
            ScheduledFuture<?> stop = hardStop.get(); if (stop != null) stop.cancel(false);
            Thread.interrupted();
        }
        if (timedOut.get()) {
            CleanupTimedOut timeout = new CleanupTimedOut("CLEANUP_TIMEOUT: cleanup exceeded " + cleanupBudgetMillis + " milliseconds");
            if (result != null) timeout.addSuppressed(result);
            return timeout;
        }
        return result;
    }

    private void cleanupFailure(Throwable cleanupFailure) {
        if (failure == null) { fail(ReportModels.FailurePhase.CLEANUP, cleanupFailure); return; }
        StringWriter writer = new StringWriter(); cleanupFailure.printStackTrace(new PrintWriter(writer));
        String detail = "Secondary cleanup failure: " + (cleanupFailure.getMessage() == null ? cleanupFailure : cleanupFailure.getMessage());
        ReportModels.Failure first = failure;
        String stack = (first.stackTrace() == null ? "" : first.stackTrace()) + System.lineSeparator() + detail + System.lineSeparator() + writer;
        failure = new ReportModels.Failure(first.phase(), first.code(), first.message() + System.lineSeparator() + detail,
                first.expected(), first.actual(), stack);
        note(null, "SECONDARY_CLEANUP_FAILURE", detail, List.of());
    }

    private void fail(ReportModels.FailurePhase phase, Throwable thrown) {
        if (failure != null) return;
        failurePhase = phase;
        Throwable cause = thrown instanceof java.util.concurrent.CompletionException && thrown.getCause() != null ? thrown.getCause() : thrown;
        String message = cause.getMessage() == null ? cause.toString() : cause.getMessage();
        String code = message.contains(":") ? message.substring(0, message.indexOf(':')).trim() : cause instanceof TestTimeout ? "TIMEOUT" : "TEST_FAILURE";
        Object expected = cause instanceof TestFailure tf && tf.expected() != null ? tf.expected().toJsonValue() : null;
        Object actual = cause instanceof TestFailure tf && tf.actual() != null ? tf.actual().toJsonValue() : null;
        java.io.StringWriter writer = new java.io.StringWriter(); cause.printStackTrace(new java.io.PrintWriter(writer)); String trace = writer.toString();
        failure = new ReportModels.Failure(phase, code, message, expected, actual, trace);
    }

    public ReportModels.Failure failure() { return failure; }
    public ReportModels.FailurePhase failurePhase() { return failurePhase == null ? ReportModels.FailurePhase.EXECUTE : failurePhase; }
    public ReportModels.CleanupStatus cleanupStatus() { return cleanupStatus; }
    public synchronized List<ReportModels.Step> steps() { return List.copyOf(steps); }
    public synchronized List<ReportModels.Screenshot> screenshots() { return List.copyOf(screenshots); }
    public synchronized List<ReportModels.Note> notes() { return List.copyOf(notes); }

    @Override public void started(String id, int timeoutTicks, Instant startedAt, long startTick) {
        if (active != null) throw new IllegalStateException("Concurrent steps are not supported");
        active = new MutableStep(id, timeoutTicks, startedAt, startTick);
        failurePhase = ReportModels.FailurePhase.STEP;
    }
    @Override public void targetTickStarted(String id, long tick) {
        MutableStep current = active;
        if (current != null && current.id.equals(id)) current.startTick = tick;
    }
    @Override public void finished(String id, Object actual, Throwable thrown, boolean timedOut, Instant startedAt, long durationMs, long startTick, long endTick) {
        MutableStep current = active;
        if (current == null || !current.id.equals(id)) throw new IllegalStateException("Mismatched step completion: " + id);
        ReportModels.StepStatus status = thrown == null ? ReportModels.StepStatus.PASS : timedOut || thrown instanceof TestTimeout ? ReportModels.StepStatus.TIMEOUT : thrown instanceof InterruptedException ? ReportModels.StepStatus.CANCELLED : ReportModels.StepStatus.FAIL;
        ReportModels.Failure stepFailure = thrown == null ? null : failureValue(ReportModels.FailurePhase.STEP, thrown);
        Object actualJson = toJson(actual);
        Object expectedJson = null;
        if (thrown instanceof TestFailure testFailure) {
            if (testFailure.expected() != null) expectedJson = testFailure.expected().toJsonValue();
            if (testFailure.actual() != null) actualJson = testFailure.actual().toJsonValue();
        }
        synchronized (this) { steps.add(new ReportModels.Step(id, "test-action", status, current.mode, current.startedAt.toString(), Math.max(0, durationMs), current.startTick < 0 ? null : current.startTick, endTick < 0 ? null : endTick, expectedJson == null ? current.expected : expectedJson, actualJson, reportVec(current.requested), reportVec(current.serverReceived), reportVec(current.actual), stepFailure)); }
        System.out.println("TEST_STEP status=" + status + " step=" + id + " movement=" + current.mode
                + " startTick=" + (current.startTick < 0 ? "unknown" : current.startTick)
                + " endTick=" + (endTick < 0 ? "unknown" : endTick)
                + " expected=" + diagnostic(expectedJson == null ? current.expected : expectedJson)
                + " actual=" + diagnostic(actualJson)
                + (stepFailure == null ? "" : " failureCode=" + stepFailure.code()));
        active = null;
        if (thrown != null && failure == null) {
            failure = stepFailure;
            System.err.println("TEST_FIRST_FAILURE step=" + id + " code=" + stepFailure.code()
                    + " expected=" + diagnostic(stepFailure.expected()) + " actual=" + diagnostic(stepFailure.actual())
                    + " tick=" + (current.startTick < 0 ? "unknown" : current.startTick));
        }
    }
    @Override public void movement(String mode, Vec3 requested, Vec3 serverReceived, Vec3 actual) {
        MutableStep current = active; if (current == null) return;
        current.mode = switch (mode) { case "input" -> ReportModels.MovementMode.INPUT; case "teleport" -> ReportModels.MovementMode.TELEPORT; default -> ReportModels.MovementMode.NONE; };
        if (requested != null) current.requested = requested; if (serverReceived != null) current.serverReceived = serverReceived; if (actual != null) current.actual = actual;
    }
    @Override public synchronized void note(String stepId, String code, String message, List<String> omittedCoverage) { if (stepId == null && active != null) stepId = active.id; notes.add(new ReportModels.Note(stepId, code, message, omittedCoverage)); }
    @Override public synchronized void screenshot(ReportModels.Screenshot screenshot) { if (screenshots.size() < 1) screenshots.add(screenshot); }

    private void captureFirstFailedStep() {
        if (failure == null || !screenshots.isEmpty()) return;
        String firstFailedStepId = steps.stream()
                .filter(step -> step.status() != ReportModels.StepStatus.PASS)
                .map(ReportModels.Step::id)
                .findFirst().orElse(null);
        if (firstFailedStepId == null) return;
        try { operations.capture(firstFailedStepId); }
        catch (Throwable captureFailure) {
            note(firstFailedStepId, "SCREENSHOT_FAILED", captureFailure.toString(), List.of());
        }
    }

    private static String diagnostic(Object value) {
        if (value == null) return "null";
        try { return TestValue.of(value).toJsonValue().toString(); }
        catch (RuntimeException unsupported) { return String.valueOf(value); }
    }

    private static ReportModels.Failure failureValue(ReportModels.FailurePhase phase, Throwable thrown) {
        String message = thrown.getMessage() == null ? thrown.toString() : thrown.getMessage();
        String code = message.contains(":") ? message.substring(0, message.indexOf(':')).trim() : thrown instanceof TestTimeout ? "TIMEOUT" : "TEST_FAILURE";
        Object expected = thrown instanceof TestFailure tf && tf.expected() != null ? tf.expected().toJsonValue() : null;
        Object actual = thrown instanceof TestFailure tf && tf.actual() != null ? tf.actual().toJsonValue() : null;
        java.io.StringWriter writer = new java.io.StringWriter(); thrown.printStackTrace(new java.io.PrintWriter(writer));
        return new ReportModels.Failure(phase, code, message, expected, actual, writer.toString());
    }
    private static Object toJson(Object value) { return value == null ? null : TestValue.of(LatticeTestCase.jsonValue(value)).toJsonValue(); }
    private static ReportModels.Vec3 reportVec(Vec3 value) { return value == null ? null : new ReportModels.Vec3(value.x(), value.y(), value.z()); }
    private static final class MutableStep {
        final String id; final int timeoutTicks; final Instant startedAt; volatile long startTick;
        volatile ReportModels.MovementMode mode = ReportModels.MovementMode.NONE; volatile Object expected; volatile Vec3 requested, serverReceived, actual;
        MutableStep(String id, int timeoutTicks, Instant startedAt, long startTick) { this.id = id; this.timeoutTicks = timeoutTicks; this.startedAt = startedAt; this.startTick = startTick; }
    }
    private static final class CleanupTimedOut extends RuntimeException { CleanupTimedOut(String message) { super(message); } }
}
