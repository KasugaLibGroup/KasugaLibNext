package cn.kycraft.lattice.core.saved;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

class ExternalNbtViewTest {
    private static ExternalNbtView<CompoundTag> newView(
            String name,
            ExternalNbtView.Limits limits,
            ExternalNbtView.SharedBudget budget,
            AtomicLong clock,
            java.util.concurrent.Executor decodeExecutor,
            ExternalNbtView.CompressedWriter writer) {
        return new ExternalNbtView<>(
                ResourceLocation.fromNamespaceAndPath("lattice_test", name),
                (tag, registries) -> tag,
                limits,
                budget,
                clock::get,
                decodeExecutor,
                writer,
                false);
    }

    @Test
    void chunkedTransferAndExplicitNullSnapshotSemantics() {
        var clock = new AtomicLong(1_000L);
        var budget = new ExternalNbtView.SharedBudget(1 << 20, 2, 16);
        var view =
                newView(
                        "null_semantics",
                        ExternalNbtView.Limits.DEFAULT,
                        budget,
                        clock,
                        Runnable::run,
                        net.minecraft.nbt.NbtIo::writeCompressed);
        Object session = new Object();
        UUID id = UUID.randomUUID();

        CompoundTag payload = new CompoundTag();
        payload.putString("Title", "interlocking");
        payload.put("Bulk", new ByteArrayTag(new byte[ExternalNbtView.CHUNK * 2 + 123]));

        List<ExternalNbtView.Part> parts = new ArrayList<>();
        view.encodeAndSend(7, id, payload, "tester", parts::add);
        assertTrue(parts.size() >= 1);
        for (var part : parts) {
            view.acceptPacket(part, 7, session, null, Runnable::run);
        }
        assertNotNull(view.get(id));
        assertEquals("interlocking", view.get(id).getString("Title"));
        assertFalse(view.failed(id));
        assertFalse(view.absent(id));
        assertEquals(0L, budget.bufferedBytes());

        // Explicit send(..., null) marks absent without marking failed, and evicts the old value.
        List<ExternalNbtView.Part> nullParts = new ArrayList<>();
        view.encodeAndSend(7, id, null, "tester", nullParts::add);
        assertEquals(1, nullParts.size());
        view.acceptPacket(nullParts.getFirst(), 7, session, null, Runnable::run);
        assertNull(view.get(id));
        assertFalse(view.failed(id), "Explicit null snapshot must not be marked failed");
        assertTrue(view.absent(id), "Explicit null snapshot must be marked absent");

        // An empty DATA transfer is malformed and must still mark failed (not absent).
        view.acceptPacket(
                new ExternalNbtView.Part(
                        ResourceLocation.fromNamespaceAndPath("lattice_test", "null_semantics"),
                        7,
                        id,
                        ExternalNbtView.Kind.DATA,
                        true,
                        true,
                        new byte[0]),
                7,
                session,
                null,
                Runnable::run);
        assertTrue(view.failed(id));
        assertFalse(view.absent(id));
    }

    @Test
    void enforcesPerDocumentAndSharedBufferedByteCapsAndTimeoutCleanup() {
        var clock = new AtomicLong(0L);
        var limits =
                new ExternalNbtView.Limits(
                        2048, // 2 KiB per document compressed
                        1L << 20,
                        8,
                        8,
                        8,
                        TimeUnit.SECONDS.toNanos(10));
        var budget = new ExternalNbtView.SharedBudget(3000, 2, 8);
        var viewA =
                newView(
                        "cap_a",
                        limits,
                        budget,
                        clock,
                        Runnable::run,
                        net.minecraft.nbt.NbtIo::writeCompressed);
        var viewB =
                newView(
                        "cap_b",
                        limits,
                        budget,
                        clock,
                        Runnable::run,
                        net.minecraft.nbt.NbtIo::writeCompressed);
        Object session = new Object();

        // 1. Per-document compressed limit (2048 bytes) rejects oversized partial payload.
        UUID tooBig = UUID.randomUUID();
        viewA.acceptPacket(
                new ExternalNbtView.Part(
                        ResourceLocation.fromNamespaceAndPath("lattice_test", "cap_a"),
                        1,
                        tooBig,
                        ExternalNbtView.Kind.DATA,
                        true,
                        false,
                        new byte[2049]),
                1,
                session,
                null,
                Runnable::run);
        assertTrue(viewA.failed(tooBig));
        assertEquals(0L, budget.bufferedBytes());

        // 2. Shared total buffered bytes across views (3000 bytes total).
        UUID partialA = UUID.randomUUID();
        UUID partialB = UUID.randomUUID();
        viewA.acceptPacket(
                new ExternalNbtView.Part(
                        ResourceLocation.fromNamespaceAndPath("lattice_test", "cap_a"),
                        1,
                        partialA,
                        ExternalNbtView.Kind.DATA,
                        true,
                        false,
                        new byte[1800]),
                1,
                session,
                null,
                Runnable::run);
        assertEquals(1800L, budget.bufferedBytes());

        // Second view tries to buffer 1500 bytes (1800 + 1500 > 3000) -> rejected immediately.
        viewB.acceptPacket(
                new ExternalNbtView.Part(
                        ResourceLocation.fromNamespaceAndPath("lattice_test", "cap_b"),
                        1,
                        partialB,
                        ExternalNbtView.Kind.DATA,
                        true,
                        false,
                        new byte[1500]),
                1,
                session,
                null,
                Runnable::run);
        assertTrue(viewB.failed(partialB));
        assertEquals(1800L, budget.bufferedBytes());

        // 3. Advancing clock past timeout expires partialA and releases its 1800 reserved bytes.
        clock.addAndGet(TimeUnit.SECONDS.toNanos(11));
        assertNull(viewA.get(partialA));
        assertTrue(viewA.failed(partialA));
        assertEquals(0L, budget.bufferedBytes());
    }

    @Test
    void capsNbtAccounterAndServerSerializationFailures() {
        var clock = new AtomicLong(0L);
        // Tiny 256-byte uncompressed NbtAccounter limit to verify decompression bomb protection.
        var strictLimits =
                new ExternalNbtView.Limits(
                        64 * 1024,
                        256L,
                        8,
                        8,
                        8,
                        TimeUnit.SECONDS.toNanos(30));
        var budget = new ExternalNbtView.SharedBudget(1 << 20, 2, 8);
        var view =
                newView(
                        "accounter_cap",
                        strictLimits,
                        budget,
                        clock,
                        Runnable::run,
                        net.minecraft.nbt.NbtIo::writeCompressed);
        Object session = new Object();
        UUID bombId = UUID.randomUUID();
        CompoundTag bigUncompressed = new CompoundTag();
        // Highly compressible zeroes: tiny gzip, >256 bytes uncompressed NBT.
        bigUncompressed.put("Zeroes", new ByteArrayTag(new byte[4096]));

        List<ExternalNbtView.Part> parts = new ArrayList<>();
        view.encodeAndSend(3, bombId, bigUncompressed, "tester", parts::add);
        for (var p : parts) view.acceptPacket(p, 3, session, null, Runnable::run);
        assertNull(view.get(bombId));
        assertTrue(view.failed(bombId));
        assertEquals(0L, budget.bufferedBytes());

        // Server IOException logs and sends Kind.ERROR instead of throwing UncheckedIOException.
        var failingWriterView =
                newView(
                        "io_fail",
                        ExternalNbtView.Limits.DEFAULT,
                        budget,
                        clock,
                        Runnable::run,
                        (tag, out) -> {
                            throw new IOException("simulated disk/stream failure");
                        });
        UUID ioFailId = UUID.randomUUID();
        List<ExternalNbtView.Part> errorParts = new ArrayList<>();
        assertDoesNotThrow(
                () ->
                        failingWriterView.encodeAndSend(
                                3, ioFailId, new CompoundTag(), "tester", errorParts::add));
        assertEquals(1, errorParts.size());
        assertEquals(ExternalNbtView.Kind.ERROR, errorParts.getFirst().kind());
        failingWriterView.acceptPacket(errorParts.getFirst(), 3, session, null, Runnable::run);
        assertTrue(failingWriterView.failed(ioFailId));
        assertFalse(failingWriterView.absent(ioFailId));
    }

    @Test
    void boundsConcurrentDecodesAndEvictsBoundedCaches() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            var clock = new AtomicLong(0L);
            var limits =
                    new ExternalNbtView.Limits(
                            64 * 1024,
                            1L << 20,
                            16,
                            3, // max 3 cached values (LRU)
                            3, // max 3 tracked failed/absent IDs
                            TimeUnit.SECONDS.toNanos(30));
            var budget = new ExternalNbtView.SharedBudget(1 << 20, 2, 16);
            var activeWorkers = new AtomicInteger();
            var maxObservedConcurrency = new AtomicInteger();
            var enteredTwo = new CountDownLatch(2);
            var releaseGate = new CountDownLatch(1);
            var allDone = new CountDownLatch(5);

            var view =
                    new ExternalNbtView<String>(
                            ResourceLocation.fromNamespaceAndPath("lattice_test", "concurrency"),
                            (tag, registries) -> {
                                int concurrent = activeWorkers.incrementAndGet();
                                maxObservedConcurrency.accumulateAndGet(concurrent, Math::max);
                                enteredTwo.countDown();
                                try {
                                    releaseGate.await(5, TimeUnit.SECONDS);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    activeWorkers.decrementAndGet();
                                }
                                return tag.getString("V");
                            },
                            limits,
                            budget,
                            clock::get,
                            pool,
                            net.minecraft.nbt.NbtIo::writeCompressed,
                            false);

            Object session = new Object();
            List<Runnable> clientQueue = new ArrayList<>();
            List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                UUID id = UUID.randomUUID();
                ids.add(id);
                CompoundTag t = new CompoundTag();
                t.putString("V", "doc-" + i);
                List<ExternalNbtView.Part> parts = new ArrayList<>();
                view.encodeAndSend(9, id, t, "tester", parts::add);
                for (var p : parts) {
                    view.acceptPacket(
                            p,
                            9,
                            session,
                            null,
                            task -> {
                                synchronized (clientQueue) {
                                    clientQueue.add(task);
                                }
                                allDone.countDown();
                            });
                }
            }

            assertTrue(enteredTwo.await(5, TimeUnit.SECONDS));
            Thread.sleep(50);
            assertEquals(2, maxObservedConcurrency.get(), "Must never exceed maxConcurrentDecodes");
            releaseGate.countDown();
            assertTrue(allDone.await(5, TimeUnit.SECONDS));
            assertEquals(2, maxObservedConcurrency.get());

            List<Runnable> tasks;
            synchronized (clientQueue) {
                tasks = List.copyOf(clientQueue);
            }
            tasks.forEach(Runnable::run);
            assertEquals(0L, budget.bufferedBytes());

            // maxCachedValues = 3 -> earliest 2 of 5 values were evicted by LRU.
            assertNull(view.get(ids.get(0)));
            assertNull(view.get(ids.get(1)));
            assertEquals("doc-2", view.get(ids.get(2)));
            assertEquals("doc-3", view.get(ids.get(3)));
            assertEquals("doc-4", view.get(ids.get(4)));
        } finally {
            pool.shutdownNow();
        }
    }
}
