package cn.kycraft.lattice.testkit;

import java.util.concurrent.CompletableFuture;

/** Signals that held client controls have actually been released on the client thread. */
final class ClientInputReleaseSignal {
    private final CompletableFuture<Void> released = new CompletableFuture<>();

    CompletableFuture<Void> await(CompletableFuture<Void> clientQueue, CompletableFuture<Void> serverQueue) {
        return CompletableFuture.allOf(clientQueue, serverQueue, released);
    }

    boolean isDone() { return released.isDone(); }

    void releaseOnClientThread(Runnable release) {
        if (released.isDone()) return;
        try {
            release.run();
            released.complete(null);
        } catch (RuntimeException | Error failure) {
            released.completeExceptionally(failure);
            throw failure;
        }
    }
}
