package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.CrossThreadWaitRejected;
import cn.kycraft.lattice.testkit.TargetThreadUnavailable;
import cn.kycraft.lattice.testkit.ThreadBridge;
import cn.kycraft.lattice.testkit.TickAction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class ThreadBridgeRuntimeTest {
    private FakeDispatcher dispatcher;

    @BeforeEach void install() { dispatcher = new FakeDispatcher(); ThreadBridgeRuntime.install(dispatcher); }
    @AfterEach void uninstall() { ThreadBridgeRuntime.uninstall(dispatcher); }

    @Test
    void sameTargetShortCallbackRunsInlineAndTickWaitIsRejected() throws Exception {
        AtomicInteger invoked = new AtomicInteger();
        dispatcher.directTarget = ThreadBridgeRuntime.Target.CLIENT;
        assertEquals(7, ThreadBridge.onClient(() -> { invoked.incrementAndGet(); return 7; }, 1));
        assertEquals(1, invoked.get());
        assertThrows(CrossThreadWaitRejected.class, () -> ThreadBridge.onClientTicks(1, invoked::incrementAndGet));
        assertEquals(1, invoked.get());
    }

    @Test
    void synchronousCrossTargetWaitsAreRejectedInBothDirections() {
        ThreadBridgeRuntime.Target prior = ThreadBridgeRuntime.enter(ThreadBridgeRuntime.Target.CLIENT);
        try { assertThrows(CrossThreadWaitRejected.class, () -> ThreadBridge.onServer(() -> null, 1)); }
        finally { ThreadBridgeRuntime.leave(prior); }
        prior = ThreadBridgeRuntime.enter(ThreadBridgeRuntime.Target.SERVER);
        try { assertThrows(CrossThreadWaitRejected.class, () -> ThreadBridge.onClient(() -> null, 1)); }
        finally { ThreadBridgeRuntime.leave(prior); }
    }

    @Test
    void checkedExceptionAndErrorAreRethrownAsTheOriginalObjects() {
        dispatcher.runOnSubmit = true;
        IOException exception = new IOException("same object");
        IOException observed = assertThrows(IOException.class, () -> ThreadBridge.onClient(() -> { throw exception; }, 1));
        assertSame(exception, observed);
        AssertionError error = new AssertionError("same error");
        AssertionError observedError = assertThrows(AssertionError.class, () -> ThreadBridge.onServer(() -> { throw error; }, 1));
        assertSame(error, observedError);
    }

    @Test
    void repeatedCallbackRunsOnceForEachTargetTick() throws Exception {
        dispatcher.runTickCallbacks = true;
        AtomicInteger count = new AtomicInteger();
        ThreadBridge.onServerTicks(4, count::incrementAndGet);
        assertEquals(4, count.get());
    }

    @Test
    void stalledHeartbeatAndClosingDispatcherFailWithoutWaitingForWallDeadline() {
        dispatcher.heartbeat = System.nanoTime() - TimeUnit.SECONDS.toNanos(3);
        assertThrows(TargetThreadUnavailable.class, () -> ThreadBridge.onClient(() -> 1, 1));
        dispatcher.closing = true;
        assertThrows(TargetThreadUnavailable.class, () -> ThreadBridge.onServer(() -> 1, 1));
    }

    @Test
    void interruptedRunnerCancelsQueuedActionAndRequestsInputRelease() throws Exception {
        AtomicBoolean sideEffect = new AtomicBoolean();
        AtomicReference<Throwable> observed = new AtomicReference<>();
        Thread caller = new Thread(() -> {
            try { ThreadBridge.onClient(() -> { sideEffect.set(true); return null; }, 20); }
            catch (Throwable failure) { observed.set(failure); }
        }, "interrupted-bridge-caller");
        caller.start();
        assertTrue(dispatcher.submitted.await(1, TimeUnit.SECONDS));
        caller.interrupt();
        caller.join(1000);
        assertFalse(caller.isAlive());
        assertInstanceOf(InterruptedException.class, observed.get());
        assertTrue(dispatcher.submittedFuture.isCancelled());
        assertEquals(1, dispatcher.cancelNotifications.get());
        dispatcher.runQueuedIfPending();
        assertFalse(sideEffect.get(), "cancelled queued callbacks must not run after the waiting runner returns");
    }

    private static final class FakeDispatcher implements ThreadBridgeRuntime.Dispatcher {
        volatile ThreadBridgeRuntime.Target directTarget;
        volatile boolean runOnSubmit;
        volatile boolean runTickCallbacks;
        volatile boolean closing;
        volatile long heartbeat = System.nanoTime();
        final CountDownLatch submitted = new CountDownLatch(1);
        volatile CompletableFuture<?> submittedFuture;
        volatile java.util.concurrent.Callable<?> submittedAction;
        final AtomicInteger cancelNotifications = new AtomicInteger();
        @Override public boolean isTargetThread(ThreadBridgeRuntime.Target target) { return target == directTarget; }
        @Override public ThreadBridgeRuntime.Target currentTarget() { return null; }
        @Override public long tick(ThreadBridgeRuntime.Target target) { return 0; }
        @Override public long heartbeatNanos(ThreadBridgeRuntime.Target target) { return heartbeat; }
        @Override public <T> CompletableFuture<T> submit(ThreadBridgeRuntime.Target target, java.util.concurrent.Callable<T> action, long deadlineTick) {
            CompletableFuture<T> result = new CompletableFuture<>();
            submittedFuture = result; submittedAction = action; submitted.countDown();
            if (runOnSubmit) try { result.complete(action.call()); } catch (Throwable thrown) { result.completeExceptionally(thrown); }
            return result;
        }
        @Override public CompletableFuture<Void> submitTicks(ThreadBridgeRuntime.Target target, int ticks, TickAction action, long deadlineTick) {
            CompletableFuture<Void> result = new CompletableFuture<>();
            if (runTickCallbacks) {
                try { for (int i = 0; i < ticks; i++) action.run(); result.complete(null); }
                catch (Throwable thrown) { result.completeExceptionally(thrown); }
            }
            return result;
        }
        @Override public boolean isClosing() { return closing; }
        @Override public void onWaitCancelled(ThreadBridgeRuntime.Target target) { cancelNotifications.incrementAndGet(); }
        @SuppressWarnings("unchecked") void runQueuedIfPending() {
            CompletableFuture<Object> future = (CompletableFuture<Object>) submittedFuture;
            if (future != null && !future.isDone()) {
                try { future.complete(submittedAction.call()); }
                catch (Throwable thrown) { future.completeExceptionally(thrown); }
            }
        }
    }
}
