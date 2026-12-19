package cn.kycraft.lattice.core.saved;

import com.mojang.logging.LogUtils;

import net.minecraft.Util;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import org.slf4j.Logger;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * A menu-scoped, read-only client view. The server decides which documents this menu can see.
 *
 * <p>Null snapshot semantics: sending {@code null} explicitly clears any cached value or failure
 * for that document ID and records the ID as {@link #absent(UUID)} ({@link #get(UUID)} returns
 * {@code null} and {@link #failed(UUID)} returns {@code false}). Transport, limit, timeout, or
 * decode errors instead mark the ID as {@link #failed(UUID)}.
 *
 * <p>Use the cache and session methods on the client thread. Cached values are shared with readers
 * as returned by the decoder. Supply a thread-safe decoder that produces read-only values.</p>
 *
 * @param <T> decoded document type
 */
public final class ExternalNbtView<T> {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int CHUNK = 64 * 1024;

    static final int DEFAULT_MAX_DOCUMENT_COMPRESSED_BYTES = 16 << 20;
    static final long DEFAULT_MAX_TOTAL_BUFFERED_BYTES = 64L << 20;
    static final long DEFAULT_MAX_UNCOMPRESSED_NBT_BYTES = 64L << 20;
    static final int DEFAULT_MAX_CONCURRENT_DECODES = 2;
    static final int DEFAULT_MAX_QUEUED_DECODES = 64;
    static final int DEFAULT_MAX_ACTIVE_REQUESTS = 64;
    static final int DEFAULT_MAX_CACHED_VALUES = 256;
    static final int DEFAULT_MAX_TRACKED_STATUS = 512;
    static final long DEFAULT_REQUEST_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30);

    private static final Map<ResourceLocation, ExternalNbtView<?>> TYPES = new HashMap<>();
    private static final SharedBudget SHARED_BUDGET =
            new SharedBudget(
                    DEFAULT_MAX_TOTAL_BUFFERED_BYTES,
                    DEFAULT_MAX_CONCURRENT_DECODES,
                    DEFAULT_MAX_QUEUED_DECODES);

    record Limits(
            int maxDocumentCompressedBytes,
            long maxUncompressedNbtBytes,
            int maxActiveRequests,
            int maxCachedValues,
            int maxTrackedStatus,
            long requestTimeoutNanos) {
        static final Limits DEFAULT =
                new Limits(
                        DEFAULT_MAX_DOCUMENT_COMPRESSED_BYTES,
                        DEFAULT_MAX_UNCOMPRESSED_NBT_BYTES,
                        DEFAULT_MAX_ACTIVE_REQUESTS,
                        DEFAULT_MAX_CACHED_VALUES,
                        DEFAULT_MAX_TRACKED_STATUS,
                        DEFAULT_REQUEST_TIMEOUT_NANOS);
    }

    static final class SharedBudget {
        private final long maxBufferedBytes;
        private final int maxConcurrentDecodes;
        private final int maxQueuedDecodes;
        private long bufferedBytes;
        private int activeDecodes;
        private final ArrayDeque<Runnable> decodeQueue = new ArrayDeque<>();

        SharedBudget(long maxBufferedBytes, int maxConcurrentDecodes, int maxQueuedDecodes) {
            this.maxBufferedBytes = maxBufferedBytes;
            this.maxConcurrentDecodes = maxConcurrentDecodes;
            this.maxQueuedDecodes = maxQueuedDecodes;
        }

        synchronized boolean tryReserveBytes(long delta) {
            if (delta < 0 || bufferedBytes > maxBufferedBytes - delta) return false;
            bufferedBytes += delta;
            return true;
        }

        synchronized void releaseBytes(long delta) {
            if (delta <= 0) return;
            bufferedBytes = Math.max(0L, bufferedBytes - delta);
        }

        synchronized long bufferedBytes() {
            return bufferedBytes;
        }

        synchronized int activeDecodes() {
            return activeDecodes;
        }

        boolean submitDecode(Executor executor, Runnable decodeBody, Runnable onQueueRejected) {
            Runnable toStart = null;
            synchronized (this) {
                if (activeDecodes < maxConcurrentDecodes) {
                    activeDecodes++;
                    toStart = wrapDecode(executor, decodeBody);
                } else if (decodeQueue.size() < maxQueuedDecodes) {
                    decodeQueue.addLast(wrapDecode(executor, decodeBody));
                    return true;
                }
            }
            if (toStart == null) {
                onQueueRejected.run();
                return false;
            }
            try {
                executor.execute(toStart);
            } catch (RuntimeException e) {
                onDecodeFinished(executor);
                throw e;
            }
            return true;
        }

        private Runnable wrapDecode(Executor executor, Runnable decodeBody) {
            return () -> {
                try {
                    decodeBody.run();
                } finally {
                    onDecodeFinished(executor);
                }
            };
        }

        private void onDecodeFinished(Executor executor) {
            while (true) {
                Runnable next;
                synchronized (this) {
                    next = decodeQueue.pollFirst();
                    if (next == null) {
                        activeDecodes = Math.max(0, activeDecodes - 1);
                        return;
                    }
                }
                try {
                    executor.execute(next);
                    return;
                } catch (RuntimeException e) {
                    LOGGER.error("Failed to schedule queued external NBT decode", e);
                }
            }
        }
    }

    @FunctionalInterface
    interface CompressedWriter {
        void write(CompoundTag tag, OutputStream out) throws IOException;
    }

    private final class RequestState {
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        long reservedBytes;
        long lastUpdatedNanos;
        boolean decoding;
        volatile boolean cancelled;

        RequestState(long now) {
            this.lastUpdatedNanos = now;
        }

        synchronized void releaseBytes() {
            if (reservedBytes > 0) {
                budget.releaseBytes(reservedBytes);
                reservedBytes = 0;
            }
        }

        void cancelAndRelease() {
            cancelled = true;
            releaseBytes();
        }
    }

    private final ResourceLocation type;
    private final BiFunction<CompoundTag, HolderLookup.Provider, T> decoder;
    private final Limits limits;
    private final SharedBudget budget;
    private final LongSupplier clock;
    private final Executor decodeExecutor;
    private final CompressedWriter writer;
    private final Map<UUID, T> values;
    private final Set<UUID> failed = new LinkedHashSet<>();
    private final Set<UUID> absent = new LinkedHashSet<>();
    private final Map<UUID, RequestState> requests = new LinkedHashMap<>();
    private Object session;
    private long version;

    /**
     * Registers a document view under a unique identifier. Use the same identifier on both sides
     * and create the view during mod setup before menu traffic begins.
     *
     * @param type identifier used to route this view's payloads
     * @param decoder converts a document tag and the client's registry lookup into a non-null value
     *                on a background executor; concurrent documents may be decoded in parallel
     * @throws IllegalArgumentException if the view identifier is already registered
     * @throws NullPointerException if either argument is {@code null}
     */
    public ExternalNbtView(
            ResourceLocation type, BiFunction<CompoundTag, HolderLookup.Provider, T> decoder) {
        this(
                type,
                decoder,
                Limits.DEFAULT,
                SHARED_BUDGET,
                System::nanoTime,
                Util.backgroundExecutor(),
                NbtIo::writeCompressed,
                true);
    }

    ExternalNbtView(
            ResourceLocation type,
            BiFunction<CompoundTag, HolderLookup.Provider, T> decoder,
            Limits limits,
            SharedBudget budget,
            LongSupplier clock,
            Executor decodeExecutor,
            CompressedWriter writer,
            boolean registerGlobal) {
        this.type = Objects.requireNonNull(type, "type");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.decodeExecutor = Objects.requireNonNull(decodeExecutor, "decodeExecutor");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.values =
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<UUID, T> eldest) {
                        return size() > ExternalNbtView.this.limits.maxCachedValues();
                    }
                };
        if (registerGlobal && TYPES.putIfAbsent(type, this) != null)
            throw new IllegalArgumentException("Duplicate view " + type);
    }

    /**
     * Reads the current snapshot for this session. Reading prunes expired requests and refreshes
     * the cached value's eviction order.
     *
     * @param id document identifier
     * @return the cached value, or {@code null} while pending, absent, failed or not cached
     */
    public T get(UUID id) {
        pruneExpired();
        return requests.containsKey(id) ? null : values.get(id);
    }

    /**
     * Checks for a recorded transfer or decode failure after pruning expired requests.
     *
     * @param id document identifier
     * @return whether this session currently records a failure for the document
     */
    public boolean failed(UUID id) {
        pruneExpired();
        return failed.contains(id);
    }

    /**
     * Checks whether the server explicitly reported that a document was unavailable.
     *
     * @param id document identifier
     * @return whether this session currently records an explicit absence for the document
     */
    public boolean absent(UUID id) {
        pruneExpired();
        return absent.contains(id);
    }

    /**
     * Reads the change counter for invalidating derived client views. This call may expire pending
     * requests before reading the counter.
     *
     * @return the current change counter
     */
    public long version() {
        pruneExpired();
        return version;
    }

    /** Drops the active session, cancels its pending requests and clears cached values and statuses. */
    public void clear() {
        for (RequestState state : requests.values()) state.cancelAndRelease();
        requests.clear();
        values.clear();
        failed.clear();
        absent.clear();
        session = null;
        version++;
    }

    /**
     * Binds the cache to the owning menu. A change in identity clears the previous session,
     * including pending decodes. Call when the menu changes or closes.
     *
     * @param current owning menu object, compared by identity, or {@code null} when closing
     */
    public void useSession(Object current) {
        if (session == current) return;
        clear();
        session = current;
    }

    /**
     * Sends a document to one player's open menu. Call on the server thread after selecting the
     * documents the player may see. The tag is compressed during this call.
     *
     * @param player receiving player
     * @param menu receiving menu's container ID
     * @param id document identifier for subsequent client lookup
     * @param snapshot document tag, or {@code null} to record an explicit absence
     */
    public void send(ServerPlayer player, int menu, UUID id, CompoundTag snapshot) {
        encodeAndSend(
                menu,
                id,
                snapshot,
                player == null ? "<unknown>" : player.getGameProfile().getName(),
                part -> PacketDistributor.sendToPlayer(player, part));
    }

    void encodeAndSend(
            int menu,
            UUID id,
            CompoundTag snapshot,
            String targetDescription,
            Consumer<Part> sink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sink, "sink");
        if (snapshot == null) {
            sink.accept(new Part(type, menu, id, Kind.ABSENT, true, true, new byte[0]));
            return;
        }
        byte[] bytes;
        try {
            var buffer = new ByteArrayOutputStream();
            writer.write(snapshot, buffer);
            bytes = buffer.toByteArray();
        } catch (IOException e) {
            LOGGER.error(
                    "Failed to compress external NBT document {} of view {} for {} (menu {})",
                    id,
                    type,
                    targetDescription,
                    menu,
                    e);
            try {
                sink.accept(new Part(type, menu, id, Kind.ERROR, true, true, new byte[0]));
            } catch (RuntimeException sendFailure) {
                LOGGER.warn(
                        "Failed to notify client {} of external NBT serialization failure for {}",
                        targetDescription,
                        id,
                        sendFailure);
            }
            return;
        }
        if (bytes.length == 0) {
            LOGGER.error(
                    "Compressed external NBT document {} of view {} produced 0 bytes", id, type);
            sink.accept(new Part(type, menu, id, Kind.ERROR, true, true, new byte[0]));
            return;
        }
        for (int offset = 0; offset < bytes.length; offset += CHUNK) {
            int end = Math.min(bytes.length, offset + CHUNK);
            sink.accept(
                    new Part(
                            type,
                            menu,
                            id,
                            Kind.DATA,
                            offset == 0,
                            end == bytes.length,
                            Arrays.copyOfRange(bytes, offset, end)));
        }
    }

    private void accept(Part p, IPayloadContext ctx) {
        var player = ctx.player();
        acceptPacket(
                p,
                player.containerMenu.containerId,
                player.containerMenu,
                player.registryAccess(),
                ctx::enqueueWork);
    }

    void acceptPacket(
            Part p,
            int activeMenuId,
            Object menuSession,
            HolderLookup.Provider registries,
            Consumer<Runnable> clientThread) {
        if (activeMenuId != p.menu) return;
        useSession(menuSession);
        pruneExpired();

        if (p.kind == Kind.ABSENT) {
            if (!p.first || !p.last || p.bytes.length != 0) {
                LOGGER.warn(
                        "Malformed absent packet for external NBT {} in view {}", p.id, this.type);
                reject(p.id);
                return;
            }
            markAbsent(p.id);
            return;
        }
        if (p.kind == Kind.ERROR) {
            LOGGER.warn(
                    "Server reported external NBT failure for document {} in view {}",
                    p.id,
                    this.type);
            reject(p.id);
            return;
        }

        long now = clock.getAsLong();
        if (p.first) {
            RequestState old = requests.remove(p.id);
            if (old != null) old.cancelAndRelease();
            while (requests.size() >= limits.maxActiveRequests()) {
                Iterator<Map.Entry<UUID, RequestState>> it = requests.entrySet().iterator();
                if (!it.hasNext()) break;
                Map.Entry<UUID, RequestState> eldest = it.next();
                LOGGER.warn(
                        "Evicting oldest incomplete external NBT transfer {} in view {} (active request cap {} reached)",
                        eldest.getKey(),
                        this.type,
                        limits.maxActiveRequests());
                eldest.getValue().cancelAndRelease();
                it.remove();
                recordBounded(failed, eldest.getKey(), limits.maxTrackedStatus());
            }
            requests.put(p.id, new RequestState(now));
            failed.remove(p.id);
            absent.remove(p.id);
            version++;
        }
        RequestState request = requests.get(p.id);
        if (request == null || request.decoding) return;
        if (p.bytes.length > limits.maxDocumentCompressedBytes() - request.buffer.size()) {
            LOGGER.warn(
                    "External NBT transfer {} in view {} exceeded per-document compressed limit ({} bytes)",
                    p.id,
                    this.type,
                    limits.maxDocumentCompressedBytes());
            reject(p.id);
            return;
        }
        if (!budget.tryReserveBytes(p.bytes.length)) {
            LOGGER.warn(
                    "External NBT transfer {} in view {} rejected: global buffered bytes cap reached",
                    p.id,
                    this.type);
            reject(p.id);
            return;
        }
        request.reservedBytes += p.bytes.length;
        request.lastUpdatedNanos = now;
        request.buffer.writeBytes(p.bytes);
        if (!p.last) return;
        if (request.buffer.size() == 0) {
            LOGGER.warn(
                    "External NBT transfer {} in view {} ended with empty payload",
                    p.id,
                    this.type);
            reject(p.id);
            return;
        }
        request.decoding = true;
        byte[] compressed = request.buffer.toByteArray();
        request.buffer.reset();
        Object expectedSession = this.session;
        budget.submitDecode(
                decodeExecutor,
                () -> {
                    try {
                        if (request.cancelled) return;
                        T decoded = null;
                        Throwable error = null;
                        try (var input = new ByteArrayInputStream(compressed)) {
                            CompoundTag tag =
                                    NbtIo.readCompressed(
                                            input,
                                            NbtAccounter.create(limits.maxUncompressedNbtBytes()));
                            decoded = Objects.requireNonNull(decoder.apply(tag, registries));
                        } catch (Throwable t) {
                            error = t;
                        }
                        T finalValue = decoded;
                        Throwable finalError = error;
                        clientThread.accept(
                                () ->
                                        completeDecode(
                                                p.id,
                                                request,
                                                expectedSession,
                                                finalValue,
                                                finalError));
                    } finally {
                        request.releaseBytes();
                    }
                },
                () -> {
                    LOGGER.warn(
                            "External NBT transfer {} in view {} rejected: decode queue full",
                            p.id,
                            this.type);
                    reject(p.id);
                });
    }

    private void completeDecode(
            UUID id,
            RequestState request,
            Object expectedSession,
            T value,
            Throwable error) {
        request.releaseBytes();
        if (requests.get(id) != request) return;
        if (this.session != expectedSession) {
            requests.remove(id);
            return;
        }
        if (error != null) {
            LOGGER.warn("Failed to decode external NBT document {} in view {}", id, type, error);
            reject(id);
            return;
        }
        requests.remove(id);
        failed.remove(id);
        absent.remove(id);
        values.put(id, value);
        version++;
    }

    void pruneExpired() {
        if (requests.isEmpty()) return;
        long now = clock.getAsLong();
        boolean changed = false;
        Iterator<Map.Entry<UUID, RequestState>> it = requests.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, RequestState> entry = it.next();
            RequestState state = entry.getValue();
            if (!state.decoding && now - state.lastUpdatedNanos > limits.requestTimeoutNanos()) {
                LOGGER.warn(
                        "External NBT partial transfer {} in view {} timed out",
                        entry.getKey(),
                        this.type);
                state.cancelAndRelease();
                it.remove();
                values.remove(entry.getKey());
                absent.remove(entry.getKey());
                recordBounded(failed, entry.getKey(), limits.maxTrackedStatus());
                changed = true;
            }
        }
        if (changed) version++;
    }

    private void markAbsent(UUID id) {
        RequestState old = requests.remove(id);
        if (old != null) old.cancelAndRelease();
        values.remove(id);
        failed.remove(id);
        recordBounded(absent, id, limits.maxTrackedStatus());
        version++;
    }

    private void reject(UUID id) {
        RequestState old = requests.remove(id);
        if (old != null) old.cancelAndRelease();
        values.remove(id);
        absent.remove(id);
        recordBounded(failed, id, limits.maxTrackedStatus());
        version++;
    }

    private static void recordBounded(Set<UUID> set, UUID id, int maxEntries) {
        set.remove(id);
        while (set.size() >= maxEntries) {
            Iterator<UUID> it = set.iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
        set.add(id);
    }

    enum Kind {
        DATA,
        ABSENT,
        ERROR
    }

    record Part(
            ResourceLocation document,
            int menu,
            UUID id,
            Kind kind,
            boolean first,
            boolean last,
            byte[] bytes)
            implements CustomPacketPayload {
        static final Type<Part> TYPE =
                new Type<>(ResourceLocation.parse("lattice:external_nbt_view"));

        @Override
        public Type<Part> type() {
            return TYPE;
        }
    }

    static StreamCodec<RegistryFriendlyByteBuf, Part> codec() {
        return StreamCodec.of(
                (b, p) -> {
                    b.writeResourceLocation(p.document);
                    b.writeVarInt(p.menu);
                    b.writeUUID(p.id);
                    b.writeEnum(p.kind);
                    b.writeBoolean(p.first);
                    b.writeBoolean(p.last);
                    b.writeByteArray(p.bytes);
                },
                b ->
                        new Part(
                                b.readResourceLocation(),
                                b.readVarInt(),
                                b.readUUID(),
                                b.readEnum(Kind.class),
                                b.readBoolean(),
                                b.readBoolean(),
                                b.readByteArray(CHUNK)));
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(
                        Part.TYPE,
                        codec(),
                        (p, ctx) -> {
                            var view = TYPES.get(p.document);
                            if (view != null) view.accept(p, ctx);
                        });
    }
}
