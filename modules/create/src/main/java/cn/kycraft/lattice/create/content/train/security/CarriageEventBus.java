package cn.kycraft.lattice.create.content.train.security;

import com.mojang.logging.LogUtils;

import cn.kycraft.lattice.create.content.train.device.ITrainDeviceRegistration;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;

import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;
import java.util.function.Consumer;

/** Server-thread, phased device bus. Each instance belongs to exactly one stable carriage. */
public final class CarriageEventBus {
    private static final Logger LOGGER = LogUtils.getLogger();
    public record Type<T>(ResourceLocation id, Class<T> payloadClass, boolean retained) {
        public Type {
            Objects.requireNonNull(id);
            Objects.requireNonNull(payloadClass);
        }
    }

    public record Message<T>(
            UUID carriageId,
            UUID sourceId,
            long occurredTick,
            long receivedTick,
            long sequence,
            T payload) {}

    private record Key(Type<?> type, UUID source) {}

    private record Pending(
            Port source, Type<?> type, Object value, long tick, long sequence, long generation) {}

    private final class Listener<T> implements AutoCloseable {
        final Port owner;
        final Type<T> type;
        final UUID source;
        final Consumer<Message<T>> callback;
        boolean closed;

        Listener(Port owner, Type<T> type, UUID source, Consumer<Message<T>> callback) {
            this.owner = owner;
            this.type = type;
            this.source = source;
            this.callback = callback;
        }

        void deliver(Pending p, long tick) {
            if (!closed
                    && owner.active
                    && p.type.equals(type)
                    && (source == null || source.equals(p.source.id)))
                callback.accept(
                        new Message<>(
                                carriageId,
                                p.source.id,
                                p.tick,
                                tick,
                                p.sequence,
                                type.payloadClass.cast(p.value)));
        }

        public void close() {
            closed = true;
            listeners.remove(this);
        }
    }

    private record Replay(Listener<?> listener, Pending state) {}

    private final UUID carriageId;
    private final Map<UUID, Port> ports = new LinkedHashMap<>();
    private final Map<Key, Pending> latest = new LinkedHashMap<>();
    private final List<Listener<?>> listeners = new ArrayList<>();
    private final ArrayDeque<Pending> queue = new ArrayDeque<>();
    private final ArrayDeque<Replay> replays = new ArrayDeque<>();
    private boolean dispatching;

    public CarriageEventBus(UUID carriageId) {
        this.carriageId = Objects.requireNonNull(carriageId);
    }

    public Port attach(TrainDeviceLocation location, UUID id) {
        if (!carriageId.equals(location.carriageId()))
            throw new IllegalArgumentException("Wrong carriage");
        Port previous = ports.get(id);
        if (previous != null) previous.close();
        Port port = new Port(location, id);
        ports.put(id, port);
        return port;
    }

    public final class Port implements ITrainDeviceRegistration.Connection {
        private TrainDeviceLocation location;
        private final UUID id;
        private long sequence;
        private long generation;
        private boolean active = true;

        private Port(TrainDeviceLocation location, UUID id) {
            this.location = location;
            this.id = Objects.requireNonNull(id);
        }

        public TrainDeviceLocation location() {
            return location;
        }

        public UUID deviceId() {
            return id;
        }

        public boolean active() {
            return active;
        }

        public void relocate(TrainDeviceLocation next) {
            if (!carriageId.equals(next.carriageId()))
                throw new IllegalArgumentException("Wrong carriage");
            location = next;
        }

        public <T> void emit(Type<T> type, T value, long occurredTick) {
            if (!active) throw new IllegalStateException("Device disconnected");
            Objects.requireNonNull(type.payloadClass.cast(value));
            queue.add(new Pending(this, type, value, occurredTick, ++sequence, generation));
        }

        /** Null source subscribes to all devices within this carriage, never another carriage. */
        public <T> AutoCloseable subscribe(
                Type<T> type, UUID source, Consumer<Message<T>> callback) {
            if (!active) throw new IllegalStateException("Device disconnected");
            Listener<T> listener =
                    new Listener<>(this, type, source, Objects.requireNonNull(callback));
            listeners.add(listener);
            if (type.retained)
                for (Pending p : latest.values())
                    if (p.type.equals(type) && (source == null || source.equals(p.source.id)))
                        replays.add(new Replay(listener, p));
            return listener;
        }

        public <T> AutoCloseable subscribe(Type<T> type, Consumer<Message<T>> callback) {
            return subscribe(type, null, callback);
        }

        /**
         * Source changes discard queued pulses AND retained samples before publishing invalidity.
         */
        public void invalidate() {
            generation++;
            queue.removeIf(p -> p.source == this);
            latest.entrySet().removeIf(e -> e.getKey().source.equals(id));
            replays.removeIf(r -> r.state.source == this);
        }

        /** Discards queued and retained messages of a single event type without closing this port. */
        public void discardQueued(Type<?> type) {
            Objects.requireNonNull(type);
            queue.removeIf(p -> p.source == this && p.type.equals(type));
            latest.remove(new Key(type, id));
            replays.removeIf(r -> r.state.source == this && r.state.type.equals(type));
        }

        @Override
        public void close() {
            if (!active) return;
            active = false;
            invalidate();
            ports.remove(id, this);
            for (var listener : List.copyOf(listeners))
                if (listener.owner == this) listener.close();
        }
    }

    /** Publications made by listeners wait for the next phase; no recursive device execution. */
    public void dispatch(long tick) {
        if (dispatching) throw new IllegalStateException("Recursive dispatch");
        dispatching = true;
        try {
            var replayBatch = new ArrayList<>(replays);
            replays.clear();
            var batch = new ArrayList<>(queue);
            queue.clear();
            for (var r : replayBatch)
                if (r.state.source.active && r.state.generation == r.state.source.generation)
                    safeDeliver(r.listener, r.state, tick, true);
            for (Pending p : batch) {
                if (!p.source.active || p.generation != p.source.generation) continue;
                if (p.type.retained) latest.put(new Key(p.type, p.source.id), p);
                for (var listener : List.copyOf(listeners)) {
                    if (!p.source.active || p.generation != p.source.generation) break;
                    safeDeliver(listener, p, tick, false);
                }
            }
        } finally {
            dispatching = false;
        }
    }

    private void safeDeliver(Listener<?> listener, Pending pending, long tick, boolean replay) {
        try {
            listener.deliver(pending, tick);
        } catch (Exception e) {
            LOGGER.warn(
                    "Carriage {} event bus {} delivery failed on subscriber {} for event {} from {}",
                    carriageId,
                    replay ? "replay" : "live",
                    listener.owner.id,
                    pending.type.id(),
                    pending.source.id,
                    e);
        }
    }

    /** Mechanical ownership changes transfer valid state, never pending actions or pulses. */
    public void discardPending() {
        queue.clear();
        replays.clear();
    }
}
