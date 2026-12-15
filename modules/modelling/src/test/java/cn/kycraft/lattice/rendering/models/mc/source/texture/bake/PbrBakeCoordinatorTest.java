package cn.kycraft.lattice.rendering.models.mc.source.texture.bake;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PbrBakeCoordinatorTest {
    private static final PbrBakeProfile PROFILE = new PbrBakeProfile(.5f, 10, 0f, .08f, 0f);

    @TempDir Path root;

    @Test void queuedBakeFromBeforeClearDoesNotReachTheRenderThread() throws Exception {
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        var renderQueue = new ArrayList<Runnable>();
        var coordinator = new PbrBakeCoordinator(() -> root.resolve("cache"),
                (image, profile) -> fail("A stale queued request should not bake"));
        try {
            var bake = coordinator.bakeMissing(source, PROFILE, Runnable::run, renderQueue::add);
            assertEquals(1, renderQueue.size());
            coordinator.clearCache();
            renderQueue.getFirst().run();
            bake.get(5, TimeUnit.SECONDS);
            assertTrue(coordinator.states().isEmpty());
            assertEquals(0, coordinator.stats().liveMemoryResults());
            assertFalse(Files.exists(root.resolve("cache")));
        } finally {
            coordinator.shutdown();
        }
    }

    @Test void inFlightBakeCannotRepopulateCacheAfterClear() throws Exception {
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        PbrBakeResult stale = new PbrBakeResult(source, source);
        var freshImage = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        PbrBakeResult fresh = new PbrBakeResult(freshImage, freshImage);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        Path cache = root.resolve("cache");
        var coordinator = new PbrBakeCoordinator(() -> cache, (image, profile) -> {
            if (calls.getAndIncrement() != 0) return fresh;
            entered.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) return fail("Timed out waiting for clear");
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                return fail(failure);
            }
            return stale;
        });
        var worker = Executors.newSingleThreadExecutor();
        try {
            var old = worker.submit(() -> coordinator.getOrBake(source, PROFILE));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            coordinator.clearCache();
            release.countDown();
            assertSame(stale, old.get(5, TimeUnit.SECONDS), "The original caller keeps its result");
            assertTrue(coordinator.states().isEmpty(), "Old completion must not publish READY");
            assertEquals(0, coordinator.stats().liveMemoryResults());
            assertFalse(Files.exists(cache), "Old completion must not schedule a disk write");

            assertSame(fresh, coordinator.getOrBake(source, PROFILE), "New request must bake again");
            assertEquals(2, calls.get());
            assertEquals(1, coordinator.stats().liveMemoryResults());
            assertEquals(1, coordinator.states().size());
            assertTrue(coordinator.states().containsValue(PbrBakeState.READY));
        } finally {
            release.countDown();
            worker.close();
            coordinator.shutdown();
        }

        try (var entries = Files.list(cache)) {
            Path entry = entries.findFirst().orElseThrow();
            assertNotNull(PbrCacheWriter.read(entry, source), "A current request still persists both maps");
        }
    }
}
