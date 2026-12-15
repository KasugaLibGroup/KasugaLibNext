package cn.kycraft.lattice.testkit;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class ClientInputReleaseSignalTest {
    @Test
    void closeDrainWaitsForClientThreadInputReleaseAfterBothQueuesDrain() throws Exception {
        ClientInputReleaseSignal releaseSignal = new ClientInputReleaseSignal();
        CompletableFuture<Void> clientQueueDrained = new CompletableFuture<>();
        CompletableFuture<Void> serverQueueDrained = new CompletableFuture<>();
        CompletableFuture<Void> closeDrain = releaseSignal.await(clientQueueDrained, serverQueueDrained);
        AtomicReference<Thread> releasedOn = new AtomicReference<>();

        clientQueueDrained.complete(null);
        serverQueueDrained.complete(null);
        assertFalse(closeDrain.isDone(), "empty queues cannot stand in for client control release");

        Thread clientThread = new Thread(() -> releaseSignal.releaseOnClientThread(() -> releasedOn.set(Thread.currentThread())), "client-release-signal-test");
        clientThread.start();
        clientThread.join(1000);
        assertFalse(clientThread.isAlive());
        closeDrain.get(1, TimeUnit.SECONDS);
        assertSame(clientThread, releasedOn.get(), "release must run on the client callback thread");
    }

    @Test
    void releaseFailureFailsTheCloseDrain() {
        ClientInputReleaseSignal releaseSignal = new ClientInputReleaseSignal();
        CompletableFuture<Void> drain = releaseSignal.await(CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(null));
        IllegalStateException original = new IllegalStateException("control release failed");

        assertSame(original, assertThrows(IllegalStateException.class,
                () -> releaseSignal.releaseOnClientThread(() -> { throw original; })));
        java.util.concurrent.CompletionException observed = assertThrows(java.util.concurrent.CompletionException.class, drain::join);
        assertSame(original, observed.getCause());
    }

}
