package cn.kycraft.lattice.rendering.models.mc.source.texture.bake;

import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public final class PbrBakeCoordinator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final PbrBakeCoordinator INSTANCE = new PbrBakeCoordinator();

    private final Map<String, PbrBakeState> states = new ConcurrentHashMap<>();
    private final Map<String, PbrBakeResult> memoryResults = new ConcurrentHashMap<>();
    private final Map<String, Object> keyLocks = new ConcurrentHashMap<>();
    private final Map<BufferedImage, ConcurrentMap<PbrBakeProfile, String>> memoizedCacheKeys =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Semaphore parallelBakes = new Semaphore(2);
    private final PbrBaker cpuBaker;
    private final GpuStylizedPbrBaker gpuBaker = new GpuStylizedPbrBaker();
    private final AtomicInteger gpuBakeCount = new AtomicInteger();
    private final AtomicInteger cpuBakeCount = new AtomicInteger();
    private final AtomicInteger cacheHitCount = new AtomicInteger();
    private final AtomicInteger memoryHitCount = new AtomicInteger();
    private final AtomicInteger failureCount = new AtomicInteger();
    private final AtomicLong requestCount = new AtomicLong();
    private final AtomicLong cacheKeyComputations = new AtomicLong();
    private final AtomicLong cacheKeyMemoHits = new AtomicLong();
    private final AtomicLong cacheKeyNanos = new AtomicLong();
    private final AtomicLong diskReadNanos = new AtomicLong();
    private final AtomicLong gpuBakeNanos = new AtomicLong();
    private final AtomicLong cpuBakeNanos = new AtomicLong();
    private final AtomicLong diskWriteNanos = new AtomicLong();
    private final PbrCacheWriter writer = new PbrCacheWriter(diskWriteNanos);
    private final Object cachePublication = new Object();
    private final Supplier<Path> cacheDirectory;
    // Null while clearing. A queued or running operation can only publish to the epoch it entered.
    private volatile Object cacheGeneration = new Object();
    private volatile boolean gpuDisabled;

    private PbrBakeCoordinator() {
        this(() -> Minecraft.getInstance().gameDirectory.toPath().resolve("cache").resolve("lattice-pbr"), new StylizedPbrBaker());
    }

    PbrBakeCoordinator(Supplier<Path> cacheDirectory, PbrBaker cpuBaker) {
        this.cacheDirectory = cacheDirectory;
        this.cpuBaker = cpuBaker;
    }

    private boolean isCurrent(Object generation) {
        return generation != null && cacheGeneration == generation;
    }

    private boolean publishIfCurrent(Object generation, Runnable publish) {
        synchronized (cachePublication) {
            if (!isCurrent(generation)) return false;
            publish.run();
            return true;
        }
    }

    private void setState(Object generation, String key, PbrBakeState state) {
        publishIfCurrent(generation, () -> states.put(key, state));
    }

    private Object keyLock(Object generation, String key) {
        synchronized (cachePublication) {
            return isCurrent(generation) ? keyLocks.computeIfAbsent(key, ignored -> new Object()) : new Object();
        }
    }

    public static PbrBakeCoordinator getInstance() {
        return INSTANCE;
    }

    public PbrBakeResult getOrBake(BufferedImage source, PbrBakeProfile profile) {
        return getOrBake(source, profile, false, null, cacheGeneration);
    }

    public PbrBakeResult getOrBakeGpu(BufferedImage source, PbrBakeProfile profile) {
        if (!RenderSystem.isOnRenderThread()) {
            throw new IllegalStateException("GPU PBR baking must run on the render thread");
        }
        return getOrBake(source, profile, true, null, cacheGeneration);
    }

    /**
     * Loads an existing cache entry without baking. This method is safe to run
     * on resource-loader workers so PNG decoding does not stall the render
     * thread before a GPU bake batch.
     */
    public boolean loadFromCache(BufferedImage source, PbrBakeProfile profile) {
        Object generation = cacheGeneration;
        if (generation == null) return false;
        requestCount.incrementAndGet();
        String key = cacheKey(source, profile);
        setState(generation, key, PbrBakeState.QUEUED);
        PbrBakeResult inMemory = memoryResults.get(key);
        if (inMemory != null) {
            return recordMemoryHit(generation, key);
        }
        synchronized (keyLock(generation, key)) {
            inMemory = memoryResults.get(key);
            if (inMemory != null) {
                return recordMemoryHit(generation, key);
            }
            try {
                return loadDiskCache(key, source, generation) != null;
            } catch (IOException exception) {
                LOGGER.warn("Failed to read stylized PBR cache {}; it will be regenerated", key, exception);
                return false;
            }
        }
    }

    /** After a cache miss, wait for queue space off the render thread and dispatch only GPU work to it. */
    public CompletableFuture<Void> bakeMissing(BufferedImage source, PbrBakeProfile profile,
                                              Executor background, Executor render) {
        Object generation = cacheGeneration;
        if (generation == null) return CompletableFuture.completedFuture(null);
        return writer.reserve(source, background).thenCompose(reservation -> {
            boolean gpu = !gpuDisabled;
            try {
                return CompletableFuture.runAsync(() -> {
                    if (!isCurrent(generation)) return;
                    if (gpu) RenderSystem.assertOnRenderThread();
                    getOrBake(source, profile, gpu, reservation, generation);
                }, gpu ? render : background).whenComplete((ignored, failure) -> reservation.close());
            } catch (RuntimeException failure) {
                reservation.close();
                throw failure;
            }
        }).copy(); // Caller cancellation must not bypass permit release.
    }

    private PbrBakeResult getOrBake(BufferedImage source, PbrBakeProfile profile, boolean preferGpu,
                                    PbrCacheWriter.Reservation reservation, Object generation) {
        requestCount.incrementAndGet();
        String key = cacheKey(source, profile);
        setState(generation, key, PbrBakeState.QUEUED);
        PbrBakeResult inMemory = memoryResults.get(key);
        if (inMemory != null) {
            recordMemoryHit(generation, key);
            return inMemory;
        }

        synchronized (keyLock(generation, key)) {
            inMemory = memoryResults.get(key);
            if (inMemory != null) {
                recordMemoryHit(generation, key);
                return inMemory;
            }

            try {
                if (reservation == null) {
                    try {
                        PbrBakeResult diskCached = loadDiskCache(key, source, generation);
                        if (diskCached != null) return diskCached;
                    } catch (IOException invalidEntry) {
                        LOGGER.warn("Regenerating unreadable PBR cache entry {}", key, invalidEntry);
                    }
                }

                setState(generation, key, PbrBakeState.BAKING);
                PbrBakeResult result = null;
                if (preferGpu && !gpuDisabled) {
                    try {
                        long gpuStart = System.nanoTime();
                        result = gpuBaker.bake(source, profile);
                        gpuBakeNanos.addAndGet(System.nanoTime() - gpuStart);
                        gpuBakeCount.incrementAndGet();
                    } catch (RuntimeException exception) {
                        publishIfCurrent(generation, () -> gpuDisabled = true);
                        LOGGER.warn("GPU PBR baking is unavailable; falling back to the CPU reference baker", exception);
                    }
                }
                if (result == null) {
                    parallelBakes.acquire();
                    try {
                        long cpuStart = System.nanoTime();
                        result = cpuBaker.bake(source, profile);
                        cpuBakeNanos.addAndGet(System.nanoTime() - cpuStart);
                        cpuBakeCount.incrementAndGet();
                    } finally {
                        parallelBakes.release();
                    }
                }
                PbrBakeResult baked = result;
                publishIfCurrent(generation, () -> {
                    Path directory = cacheDirectory.get().resolve(key);
                    if (reservation == null) writer.enqueue(directory, baked);
                    else reservation.enqueue(directory, baked);
                    memoryResults.put(key, baked);
                    states.put(key, PbrBakeState.READY);
                });
                return baked;
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
                failureCount.incrementAndGet();
                setState(generation, key, PbrBakeState.FAILED);
                LOGGER.warn("Failed to bake stylized PBR texture {}; using default PBR maps", key, exception);
                return null;
            }
        }
    }

    private boolean recordMemoryHit(Object generation, String key) {
        return publishIfCurrent(generation, () -> {
            memoryHitCount.incrementAndGet();
            states.put(key, PbrBakeState.READY);
        });
    }

    private PbrBakeResult loadDiskCache(String key, BufferedImage source, Object generation) throws IOException {
        if (!isCurrent(generation)) return null;
        Path directory = cacheDirectory.get().resolve(key);
        PbrBakeResult pending = writer.pending(directory);
        if (pending != null) {
            return publishIfCurrent(generation, () -> {
                memoryResults.put(key, pending);
                memoryHitCount.incrementAndGet();
                states.put(key, PbrBakeState.READY);
            }) ? pending : null;
        }
        long diskReadStart = System.nanoTime();
        PbrBakeResult cached = PbrCacheWriter.read(directory, source);
        if (cached == null) return null;
        return publishIfCurrent(generation, () -> {
            diskReadNanos.addAndGet(System.nanoTime() - diskReadStart);
            memoryResults.put(key, cached);
            cacheHitCount.incrementAndGet();
            states.put(key, PbrBakeState.READY);
        }) ? cached : null;
    }

    public Map<String, PbrBakeState> states() {
        return Map.copyOf(states);
    }

    public PbrBakeStats stats() {
        return new PbrBakeStats(
                requestCount.get(), gpuBakeCount.get(), cpuBakeCount.get(), cacheHitCount.get(),
                memoryHitCount.get(), failureCount.get(), memoryResults.size(), cacheKeyComputations.get(),
                cacheKeyMemoHits.get(), cacheKeyNanos.get(), diskReadNanos.get(), gpuBakeNanos.get(),
                cpuBakeNanos.get(), diskWriteNanos.get(), gpuDisabled
        );
    }

    public void releaseMemoryResults() {
        memoryResults.clear();
        memoizedCacheKeys.clear();
    }

    public void shutdown() {
        writer.close();
    }

    public synchronized void clearCache() throws IOException {
        synchronized (cachePublication) {
            cacheGeneration = null;
            writer.beginClear();
        }
        try {
            writer.flush();
            Path root = cacheDirectory.get();
            if (Files.exists(root)) {
                try (var paths = Files.walk(root)) {
                    paths.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException exception) {
                            throw new RuntimeException(exception);
                        }
                    });
                } catch (RuntimeException exception) {
                    if (exception.getCause() instanceof IOException io) throw io;
                    throw exception;
                }
            }
            memoryResults.clear();
            keyLocks.clear();
            states.clear();
            gpuBakeCount.set(0);
            cpuBakeCount.set(0);
            cacheHitCount.set(0);
            memoryHitCount.set(0);
            failureCount.set(0);
            requestCount.set(0);
            cacheKeyComputations.set(0);
            cacheKeyMemoHits.set(0);
            cacheKeyNanos.set(0);
            diskReadNanos.set(0);
            gpuBakeNanos.set(0);
            cpuBakeNanos.set(0);
            diskWriteNanos.set(0);
            gpuDisabled = false;
        } finally {
            synchronized (cachePublication) {
                writer.endClear();
                cacheGeneration = new Object();
            }
        }
    }

    private String cacheKey(BufferedImage source, PbrBakeProfile profile) {
        ConcurrentMap<PbrBakeProfile, String> profileKeys;
        synchronized (memoizedCacheKeys) {
            profileKeys = memoizedCacheKeys.computeIfAbsent(source, ignored -> new ConcurrentHashMap<>());
        }
        String cached = profileKeys.get(profile);
        if (cached != null) {
            cacheKeyMemoHits.incrementAndGet();
            return cached;
        }
        return profileKeys.computeIfAbsent(profile, ignored -> {
            long start = System.nanoTime();
            String computed = computeCacheKey(source, profile);
            cacheKeyNanos.addAndGet(System.nanoTime() - start);
            cacheKeyComputations.incrementAndGet();
            return computed;
        });
    }

    private String computeCacheKey(BufferedImage source, PbrBakeProfile profile) {
        return PbrCacheKey.compute(source, profile.cacheDescriptor());
    }

    public record PbrBakeStats(
            long requests,
            int gpuBakes,
            int cpuBakes,
            int cacheHits,
            int memoryHits,
            int failures,
            int liveMemoryResults,
            long cacheKeyComputations,
            long cacheKeyMemoHits,
            long cacheKeyNanos,
            long diskReadNanos,
            long gpuBakeNanos,
            long cpuBakeNanos,
            long diskWriteNanos,
            boolean gpuDisabled
    ) {}
}
