package cn.kycraft.lattice.rendering.models.mc.source.texture.bake;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/** Bound the uncompressed images retained after atlas upload. One permit covers up to 1 MiB. */
final class PbrCacheWriter implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUDGET = 256;
    private final Semaphore capacity = new Semaphore(BUDGET, true);
    private final ExecutorService workers = Executors.newFixedThreadPool(2,
            Thread.ofPlatform().daemon().name("Lattice PBR cache ", 0).factory());
    private final Map<Path, PbrBakeResult> pending = new HashMap<>();
    private final AtomicLong writeNanos;
    private boolean closed;
    private boolean clearing;
    private long generation;

    PbrCacheWriter(AtomicLong writeNanos) {
        this.writeNanos = writeNanos;
    }

    synchronized PbrBakeResult pending(Path directory) {
        return pending.get(directory);
    }

    private static int permits(BufferedImage source) {
        long bytes = 8L * source.getWidth() * source.getHeight();
        // An oversized pair runs alone.
        return (int) Math.clamp((bytes + 1048575) >>> 20, 1L, BUDGET);
    }

    CompletableFuture<Reservation> reserve(BufferedImage source, Executor background) {
        int permits = permits(source);
        long requestedGeneration;
        synchronized (this) {
            requestedGeneration = generation;
            if (clearing || closed) return CompletableFuture.completedFuture(new Reservation(0, requestedGeneration));
            if (capacity.tryAcquire(permits)) {
                return CompletableFuture.completedFuture(new Reservation(permits, requestedGeneration));
            }
        }
        // A request queued before a clear must keep its old generation even if it
        // only acquires capacity after the clear has completed.
        return CompletableFuture.supplyAsync(() -> {
            capacity.acquireUninterruptibly(permits);
            return new Reservation(permits, requestedGeneration);
        }, background);
    }

    void enqueue(Path directory, PbrBakeResult result) {
        int permits = permits(result.normalMap());
        // This path can be called directly from the render thread. Never wait for
        // a permit held by work still queued on that same thread.
        long currentGeneration;
        synchronized (this) {
            if (clearing || closed || !capacity.tryAcquire(permits)) return;
            currentGeneration = generation;
        }
        try (Reservation reservation = new Reservation(permits, currentGeneration)) {
            reservation.enqueue(directory, result);
        }
    }

    /** Transfer ownership of the permits to a writer, or release on a skipped/failed bake. */
    final class Reservation implements AutoCloseable {
        private int permits;
        private final long reservedGeneration;

        private Reservation(int permits, long generation) {
            this.permits = permits;
            this.reservedGeneration = generation;
        }

        void enqueue(Path directory, PbrBakeResult result) {
            synchronized (PbrCacheWriter.this) {
                if (permits == 0 || closed || clearing || reservedGeneration != generation
                        || pending.putIfAbsent(directory, result) != null) return;
                int cost = permits;
                try {
                    workers.execute(() -> write(directory, result, cost));
                    permits = 0;
                } catch (RuntimeException failure) {
                    pending.remove(directory);
                    LOGGER.warn("Cannot queue PBR cache write at {}", directory, failure);
                }
            }
        }

        @Override public void close() {
            if (permits > 0) capacity.release(permits);
            permits = 0;
        }
    }

    private void write(Path directory, PbrBakeResult result, int permits) {
        long start = System.nanoTime();
        try {
            publish(directory, result);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Could not persist PBR maps at {}; keeping the baked result", directory, failure);
        } finally {
            writeNanos.addAndGet(System.nanoTime() - start);
            synchronized (this) {
                pending.remove(directory);
                notifyAll();
            }
            capacity.release(permits);
        }
    }

    // Neither a crash nor a concurrent reload can expose just one of the two maps.
    static void publish(Path directory, PbrBakeResult result) throws IOException {
        Files.createDirectories(directory.getParent());
        Path staging = Files.createTempDirectory(directory.getParent(), ".bake-");
        Path normal = staging.resolve("normal.png");
        Path specular = staging.resolve("specular.png");
        try {
            if (!ImageIO.write(result.normalMap(), "png", normal.toFile())
                    || !ImageIO.write(result.specularMap(), "png", specular.toFile())) {
                throw new IOException("No PNG encoder is available for PBR cache output");
            }
            // Another client may have published this key while we were baking.
            // Quarantine incomplete legacy entries as a pair before replacing them.
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        if (read(directory, result.normalMap()) != null) return;
                    } catch (IOException unreadable) {
                        LOGGER.debug("Replacing unreadable PBR cache entry {}", directory, unreadable);
                    }
                }
                Path invalid = staging.resolveSibling(staging.getFileName() + "-invalid");
                Files.move(directory, invalid, StandardCopyOption.ATOMIC_MOVE);
                try (Stream<Path> paths = Files.walk(invalid)) {
                    for (Path path : paths.sorted((left, right) -> right.getNameCount() - left.getNameCount()).toList()) {
                        Files.deleteIfExists(path);
                    }
                }
            }
            Files.move(staging, directory, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(normal);
            Files.deleteIfExists(specular);
            Files.deleteIfExists(staging);
        }
    }

    static PbrBakeResult read(Path directory, BufferedImage source) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return null;
        Path normal = directory.resolve("normal.png");
        Path specular = directory.resolve("specular.png");
        if (!Files.isRegularFile(normal) || !Files.isRegularFile(specular)) return null;
        BufferedImage n = ImageIO.read(normal.toFile());
        if (!matches(n, source)) return null;
        BufferedImage s = ImageIO.read(specular.toFile());
        return matches(s, source) ? new PbrBakeResult(n, s) : null;
    }

    private static boolean matches(BufferedImage map, BufferedImage source) {
        return map != null && map.getWidth() == source.getWidth() && map.getHeight() == source.getHeight();
    }

    synchronized void beginClear() {
        clearing = true;
        generation++;
    }

    synchronized void endClear() {
        clearing = false;
    }

    /** Wait only for submitted writes. A reservation may be waiting for this very thread to bake. */
    synchronized void flush() {
        boolean interrupted = false;
        while (!pending.isEmpty()) {
            try {
                wait();
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Override public void close() {
        synchronized (this) {
            closed = true;
        }
        workers.close();
    }
}
