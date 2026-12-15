package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.internal.ExceptionRelay;
import cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime;
import cn.kycraft.lattice.testkit.report.ReportModels;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class ApiAndLifecycleTest {
    @Test
    void gameOperationAdapterRethrowsTheOriginalCheckedExceptionObject() {
        IOException original = new IOException("same checked exception");
        Throwable observed = assertThrows(Throwable.class, () -> ExceptionRelay.unchecked(original));
        assertSame(original, observed);
    }

    @Test
    void lifecycleHooksAndStepActionStayOnTheRunnerAndAllowLongerStepBudgets() throws Exception {
        StepDispatcher dispatcher = new StepDispatcher();
        ThreadBridgeRuntime.install(dispatcher);
        Thread runner = Thread.currentThread();
        java.util.concurrent.atomic.AtomicReference<Thread> actionThread = new java.util.concurrent.atomic.AtomicReference<>();
        List<Thread> hooks = new ArrayList<>();
        TestCaseExecutor executor = executor(operations(ExecutionEnvironment.HEADLESS_CLIENT));
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void prepare(TestContext context) { hooks.add(Thread.currentThread()); }
            @Override protected void execute(TestContext context) throws Exception {
                hooks.add(Thread.currentThread());
                org.junit.jupiter.api.Assertions.assertEquals("on runner", step("long-budget", 201, () -> { actionThread.set(Thread.currentThread()); return "on runner"; }));
            }
            @Override protected void cleanup(TestContext context) { hooks.add(Thread.currentThread()); }
        };
        try { executor.execute(test, Optional.empty()); }
        finally { ThreadBridgeRuntime.uninstall(dispatcher); }
        assertEquals(List.of(runner, runner, runner), hooks);
        assertSame(runner, actionThread.get());
        assertEquals(ReportModels.StepStatus.PASS, executor.steps().getFirst().status());
    }

    @Test
    void responsiveActionThatReturnsAfterTickDeadlineIsRecordedAsTimeout() throws Exception {
        StepDispatcher dispatcher = new StepDispatcher();
        dispatcher.serverTick.set(39); dispatcher.submittedServerTick = 40; dispatcher.runSubmissions = true;
        ThreadBridgeRuntime.install(dispatcher);
        AtomicBoolean actionStarted = new AtomicBoolean();
        Thread runner = Thread.currentThread();
        AtomicBoolean sameThread = new AtomicBoolean();
        TestCaseExecutor executor = executor(operations(ExecutionEnvironment.HEADLESS_CLIENT));
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) throws Exception {
                try {
                    step("tick-timeout", 1, () -> {
                        org.junit.jupiter.api.Assertions.assertEquals(0L, context.currentStepStartedTick(),
                                "a pre-queue tick must not be reported as target entry");
                        ThreadBridge.onClient(() -> null, 1);
                        org.junit.jupiter.api.Assertions.assertEquals(40L, context.currentStepStartedTick());
                        sameThread.set(Thread.currentThread() == runner);
                        actionStarted.set(true);
                        try { new CountDownLatch(1).await(); }
                        catch (InterruptedException expected) { /* Deliberately return normally after the deadline interrupt. */ }
                        return "late-result";
                    });
                } catch (TestTimeout expected) { }
            }
        };
        Thread ticker = new Thread(() -> {
            while (!actionStarted.get()) Thread.onSpinWait();
            try { Thread.sleep(60); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            dispatcher.serverTick.incrementAndGet();
        }, "test-step-ticker");
        ticker.setDaemon(true); ticker.start();
        try { executor.execute(test, Optional.empty()); }
        finally { ThreadBridgeRuntime.uninstall(dispatcher); }
        ticker.join(1000);
        assertFalse(ticker.isAlive());
        assertTrue(sameThread.get());
        assertEquals(ReportModels.StepStatus.TIMEOUT, executor.steps().getFirst().status());
        assertEquals("TIMEOUT", executor.steps().getFirst().failure().code());
        assertEquals(40L, executor.steps().getFirst().startTick());
    }

    @Test
    void capturedEvidenceIsRecordedAsItsReportRelativePath() {
        EvidenceRef evidence = new EvidenceRef("screenshots/capture-step.png");
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) -> {
                    if (method.getName().equals("environment")) return ExecutionEnvironment.HEADLESS_CLIENT;
                    if (method.getName().equals("capture")) return evidence;
                    return null;
                });
        TestCaseExecutor executor = new TestCaseExecutor("capture-evidence", ExecutionEnvironment.HEADLESS_CLIENT,
                Set.of(TestCapability.CLIENT_RENDERING), Set.of(TestCapability.CLIENT_RENDERING), operations, 5L, 500L);
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) throws Exception {
                assertEquals("capture-step", evidence.relativePath(), step("capture-step", 10,
                        () -> capture("capture-step")).relativePath());
            }
        };

        executor.execute(test, Optional.empty());

        assertEquals(ReportModels.StepStatus.PASS, executor.steps().getFirst().status());
        assertEquals("screenshots/capture-step.png", executor.steps().getFirst().actual());
    }

    @Test
    void automaticFailureCaptureUsesTheFailedStepIdBeforeCleanup() {
        java.util.concurrent.atomic.AtomicReference<String> capturedStep = new java.util.concurrent.atomic.AtomicReference<>();
        AtomicBoolean cleanupSawCapture = new AtomicBoolean();
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) -> {
                    if (method.getName().equals("environment")) return ExecutionEnvironment.HEADLESS_CLIENT;
                    if (method.getName().equals("capture")) { capturedStep.set((String) args[0]); return new EvidenceRef("screenshots/failure.png"); }
                    return null;
                });
        TestCaseExecutor executor = new TestCaseExecutor("failure-capture", ExecutionEnvironment.HEADLESS_CLIENT, Set.of(), Set.of(), operations, 8L, 500L);
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) throws Exception {
                step("actual-failed-step", 10, () -> { assertTrue("expected pass", false); return null; });
            }
            @Override protected void cleanup(TestContext context) { cleanupSawCapture.set(capturedStep.get() != null); }
        };

        executor.execute(test, Optional.empty());

        assertEquals("actual-failed-step", capturedStep.get());
        assertTrue(cleanupSawCapture.get());
        assertEquals("actual-failed-step", executor.steps().getFirst().id());
    }

    @Test
    void consoleDiagnosticsIncludeStepValuesAndFirstFailureTargetTick() throws Exception {
        StepDispatcher dispatcher = new StepDispatcher();
        dispatcher.serverTick.set(6); dispatcher.submittedServerTick = 7; dispatcher.runSubmissions = true;
        ThreadBridgeRuntime.install(dispatcher);
        java.io.PrintStream oldOut = System.out;
        java.io.PrintStream oldErr = System.err;
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream error = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream out = new java.io.PrintStream(output); java.io.PrintStream err = new java.io.PrintStream(error)) {
            System.setOut(out); System.setErr(err);
            TestCaseExecutor executor = executor(operations(ExecutionEnvironment.HEADLESS_CLIENT));
            LatticeTestCase test = new LatticeTestCase() {
                @Override protected void execute(TestContext context) throws Exception {
                    step("diagnostic-step", 5, () -> {
                        ThreadBridge.onClient(() -> null, 1);
                        assertEquals("diagnostic-step", "expected-value", "actual-value");
                        return null;
                    });
                }
            };
            executor.execute(test, Optional.empty());
        } finally {
            System.setOut(oldOut); System.setErr(oldErr);
            ThreadBridgeRuntime.uninstall(dispatcher);
        }
        String stdout = output.toString(java.nio.charset.StandardCharsets.UTF_8);
        String stderr = error.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(stdout.contains("TEST_STEP status=FAIL step=diagnostic-step"));
        assertTrue(stdout.contains("startTick=7"));
        assertTrue(stdout.contains("expected=expected-value actual=actual-value"));
        assertTrue(stderr.contains("TEST_FIRST_FAILURE step=diagnostic-step"));
        assertTrue(stderr.contains("expected=expected-value actual=actual-value tick=7"));
    }

    @Test
    void testValueAndBlockSnapshotFreezeNestedMutableInputs() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("list", new ArrayList<>(List.of(1, 2)));
        byte[] bytes = {3, 4};
        List<Object> sourceList = new ArrayList<>();
        sourceList.add(nested);
        sourceList.add(bytes);
        TestValue value = TestValue.of(sourceList);
        sourceList.clear();
        nested.put("later", true);
        bytes[0] = 99;

        List<?> frozen = (List<?>) value.toJsonValue();
        Map<?, ?> frozenMap = (Map<?, ?>) frozen.getFirst();
        assertEquals(List.of(1, 2), frozenMap.get("list"));
        assertEquals(List.of((byte) 3, (byte) 4), frozen.get(1));
        assertThrows(UnsupportedOperationException.class, () -> ((List<Object>) frozenMap.get("list")).add(5));
        assertThrows(UnsupportedOperationException.class, () -> ((Map<String, Object>) frozenMap).put("x", 1));

        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("z", "last");
        properties.put("a", "first");
        BlockDataSnapshot snapshot = new BlockDataSnapshot("minecraft:chest", properties, value);
        properties.put("b", "late");
        assertEquals(List.of("a", "z"), new ArrayList<>(snapshot.properties().keySet()));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.properties().put("x", "x"));
        assertThrows(UnsupportedOperationException.class, () -> ((List<Object>) snapshot.blockEntityData().toJsonValue()).add(5));
    }

    @Test
    void testValueRejectsCustomRecursiveJsonValue() {
        TestValue recursive = new TestValue() {
            @Override public Object toJsonValue() { return this; }
        };
        assertThrows(IllegalArgumentException.class, () -> TestValue.of(recursive));
    }

    @Test
    void missingDeclaredOrBackendCapabilityStopsBeforeReadAdapterRuns() {
        AtomicBoolean readCalled = new AtomicBoolean();
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) -> {
                    if (method.getName().equals("serverRead")) { readCalled.set(true); return TestValue.of(Map.of()); }
                    if (method.getName().equals("environment")) return ExecutionEnvironment.HEADLESS_CLIENT;
                    return null;
                });
        var query = ServerReadQuery.<TestValue>domain("test.adapter", Map.of());

        TestContext notSupplied = context(Set.of(TestCapability.SERVER_READ), Set.of());
        try {
            assertThrows(TestFailure.class, () -> new TestWorld(notSupplied, operations).onServerRead(query, 1));
            assertFalse(readCalled.get());
        } finally { notSupplied.closeContext(); }

        TestContext notDeclared = context(Set.of(), Set.of(TestCapability.SERVER_READ));
        try {
            assertThrows(TestFailure.class, () -> new TestWorld(notDeclared, operations).onServerRead(query, 1));
            assertFalse(readCalled.get());
        } finally { notDeclared.closeContext(); }
    }

    @Test
    void contextCapabilitiesAndHandlesExpireAfterCleanup() {
        TestContext context = context(Set.of(TestCapability.SERVER_READ), Set.of(TestCapability.SERVER_READ));
        assertEquals(Set.of(TestCapability.SERVER_READ), context.declaredCapabilities());
        assertEquals(Set.of(TestCapability.SERVER_READ), context.backendCapabilities());
        context.capabilityGuard().require(TestCapability.SERVER_READ);
        context.closeContext();
        assertThrows(IllegalStateException.class, context::testId);
        assertThrows(IllegalStateException.class, () -> context.random().nextInt());
    }

    @Test
    void slowCleanupReturnsIncompleteAtConfiguredBoundary() {
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) ->
                        method.getName().equals("environment") ? ExecutionEnvironment.GAMETEST : null);
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) { }
            @Override protected void cleanup(TestContext context) throws Exception { new CountDownLatch(1).await(); }
        };
        TestCaseExecutor executor = new TestCaseExecutor("cleanup-budget", ExecutionEnvironment.GAMETEST,
                Set.of(), Set.of(), operations, 1L, 60L);
        long start = System.nanoTime();
        executor.execute(test, Optional.empty());
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(ReportModels.CleanupStatus.INCOMPLETE, executor.cleanupStatus());
        assertEquals("CLEANUP_TIMEOUT", executor.failure().code());
        assertTrue(elapsedMs < 1000, "cleanup should be stopped shortly after its 60 ms bound, took " + elapsedMs + "ms");
    }

    @Test
    void cleanupFailureIsAttachedToTheFirstFailureWithoutReplacingIt() {
        GameOperations operations = operations(ExecutionEnvironment.GAMETEST);
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) { assertTrue("primary", false); }
            @Override protected void cleanup(TestContext context) { throw new IllegalStateException("secondary cleanup detail"); }
        };
        TestCaseExecutor executor = new TestCaseExecutor("secondary-cleanup", ExecutionEnvironment.GAMETEST,
                Set.of(), Set.of(), operations, 3L, 500L);
        executor.execute(test, Optional.empty());
        assertEquals("assertTrue failed", executor.failure().code());
        assertTrue(executor.failure().message().contains("secondary cleanup detail"));
        assertTrue(executor.failure().stackTrace().contains("secondary cleanup detail"));
        assertEquals(false, executor.failure().actual());
        assertTrue(executor.notes().stream().anyMatch(note -> note.code().equals("SECONDARY_CLEANUP_FAILURE")));
    }

    @Test
    void lifecycleWatchdogUsesWallClockAndInterruptsRunnerBeforeGraceExpires() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch timedOut = new CountDownLatch(1);
        Thread runner = new Thread(() -> {
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException expected) { interrupted.countDown(); }
        }, "watchdog-test-runner");
        TestLifecycleWatchdog watchdog = TestLifecycleWatchdog.start(runner, Duration.ofMillis(100), timedOut::countDown);
        runner.start();
        try {
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            assertTrue(timedOut.await(2, TimeUnit.SECONDS));
            runner.join(1000);
            assertFalse(runner.isAlive());
            assertTrue(watchdog.expired());
            assertTrue(TestLifecycleWatchdog.expiredFor(runner));
        } finally { watchdog.complete(); }
        assertFalse(TestLifecycleWatchdog.expiredFor(runner));
    }

    @Test
    void watchdogInterruptionStillAllowsResponsiveCleanup() throws Exception {
        AtomicBoolean cleanupRan = new AtomicBoolean();
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) ->
                        method.getName().equals("environment") ? ExecutionEnvironment.GAMETEST : null);
        TestCaseExecutor executor = new TestCaseExecutor("watchdog-cleanup", ExecutionEnvironment.GAMETEST,
                Set.of(), Set.of(), operations, 2L, 200L);
        LatticeTestCase test = new LatticeTestCase() {
            @Override protected void execute(TestContext context) {
                try { new CountDownLatch(1).await(); }
                catch (InterruptedException expected) { Thread.currentThread().interrupt(); }
            }
            @Override protected void cleanup(TestContext context) { cleanupRan.set(true); }
        };
        Thread runner = new Thread(() -> executor.execute(test, Optional.empty()), "watchdog-cleanup-runner");
        TestLifecycleWatchdog watchdog = TestLifecycleWatchdog.start(runner, Duration.ofMillis(75), () -> {});
        runner.start();
        try {
            runner.join(1500);
            assertFalse(runner.isAlive());
            assertTrue(cleanupRan.get());
            assertEquals(ReportModels.CleanupStatus.COMPLETED, executor.cleanupStatus());
        } finally { watchdog.complete(); }
    }

    private static TestContext context(Set<TestCapability> declared, Set<TestCapability> supplied) {
        return new TestContext("api-test", ExecutionEnvironment.HEADLESS_CLIENT, declared, supplied,
                ignored -> {}, (key, value) -> {}, ignored -> {}, Optional.empty(), 7L);
    }

    private static GameOperations operations(ExecutionEnvironment environment) {
        return (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(),
                new Class<?>[]{GameOperations.class}, (proxy, method, args) -> method.getName().equals("environment") ? environment : null);
    }

    private static TestCaseExecutor executor(GameOperations operations) {
        return new TestCaseExecutor("same-thread", ExecutionEnvironment.HEADLESS_CLIENT, Set.of(), Set.of(), operations, 11L, 500L);
    }

    private static final class StepDispatcher implements ThreadBridgeRuntime.Dispatcher {
        final AtomicLong serverTick = new AtomicLong();
        volatile boolean runSubmissions;
        volatile long submittedServerTick = -1;
        @Override public boolean isTargetThread(ThreadBridgeRuntime.Target target) { return false; }
        @Override public ThreadBridgeRuntime.Target currentTarget() { return null; }
        @Override public long tick(ThreadBridgeRuntime.Target target) { return target == ThreadBridgeRuntime.Target.SERVER ? serverTick.get() : 0; }
        @Override public long heartbeatNanos(ThreadBridgeRuntime.Target target) { return System.nanoTime(); }
        @Override public <T> java.util.concurrent.CompletableFuture<T> submit(ThreadBridgeRuntime.Target target, java.util.concurrent.Callable<T> action, long deadlineTick) {
            java.util.concurrent.CompletableFuture<T> future = new java.util.concurrent.CompletableFuture<>();
            if (runSubmissions) try { if (target == ThreadBridgeRuntime.Target.CLIENT && submittedServerTick >= 0) serverTick.set(submittedServerTick); future.complete(action.call()); } catch (Throwable thrown) { future.completeExceptionally(thrown); }
            return future;
        }
        @Override public java.util.concurrent.CompletableFuture<Void> submitTicks(ThreadBridgeRuntime.Target target, int ticks, TickAction action, long deadlineTick) {
            java.util.concurrent.CompletableFuture<Void> future = new java.util.concurrent.CompletableFuture<>();
            if (runSubmissions) try { for (int i = 0; i < ticks; i++) action.run(); future.complete(null); } catch (Throwable thrown) { future.completeExceptionally(thrown); }
            return future;
        }
        @Override public boolean isClosing() { return false; }
    }
}
