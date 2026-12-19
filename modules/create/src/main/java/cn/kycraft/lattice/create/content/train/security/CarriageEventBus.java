package cn.kycraft.lattice.create.content.train.security;

import com.mojang.logging.LogUtils;

import cn.kycraft.lattice.create.content.train.device.ITrainDeviceRegistration;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;

import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;
import java.util.function.Consumer;

/**
 * Server-thread device bus for one stable carriage. Attach a port to queue events and subscribe
 * during the train's update phases. Retained event types replay their latest delivered values to
 * new subscribers on the next dispatch.
 */
public final class CarriageEventBus {
    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * Describes the payload and retention policy of a carriage event.
     *
     * @param id event identifier
     * @param payloadClass runtime class used to check payloads
     * @param retained whether to retain the latest delivered value per source for replay
     * @param <T> payload type
     */
    public record Type<T>(ResourceLocation id, Class<T> payloadClass, boolean retained) {
        public Type {
            Objects.requireNonNull(id);
            Objects.requireNonNull(payloadClass);
        }
    }

    /**
     * A delivered event with its carriage, source and timing.
     *
     * @param carriageId stable carriage identity
     * @param sourceId identifier of the emitting device
     * @param occurredTick tick supplied by the emitter
     * @param receivedTick tick of this dispatch, including when replaying a retained event
     * @param sequence sequence number assigned by the emitting port
     * @param payload value supplied by the emitter
     * @param <T> payload type
     */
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

    /**
     * Creates an empty bus for a carriage.
     *
     * @param carriageId stable carriage identity used by all attached ports
     */
    public CarriageEventBus(UUID carriageId) {
        this.carriageId = Objects.requireNonNull(carriageId);
    }

    /**
     * Attaches a device and closes any previous port for the same ID on this bus.
     *
     * @param location device location within this carriage
     * @param id device identity
     * @return the attached port
     * @throws IllegalArgumentException if the location belongs to another carriage
     */
    public Port attach(TrainDeviceLocation location, UUID id) {
        if (!carriageId.equals(location.carriageId()))
            throw new IllegalArgumentException("Wrong carriage");
        Port previous = ports.get(id);
        if (previous != null) previous.close();
        Port port = new Port(location, id);
        ports.put(id, port);
        return port;
    }

    /** Device attachment for publishing to and subscribing on this carriage's bus. */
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

        /** @return whether this port remains attached to the bus */
        public boolean active() {
            return active;
        }

        /**
         * Updates the device location while preserving the port and its subscriptions.
         *
         * @param next new location on the same stable carriage
         * @throws IllegalArgumentException if the location belongs to another carriage
         */
        public void relocate(TrainDeviceLocation next) {
            if (!carriageId.equals(next.carriageId()))
                throw new IllegalArgumentException("Wrong carriage");
            location = next;
        }

        /**
         * Queues an event for dispatch. Pass an immutable payload or a snapshot owned by the event.
         *
         * @param type event type
         * @param value non-null payload matching the event type
         * @param occurredTick server tick at which the event originated
         * @param <T> payload type
         * @throws IllegalStateException if this port has been disconnected
         */
        public <T> void emit(Type<T> type, T value, long occurredTick) {
            if (!active) throw new IllegalStateException("Device disconnected");
            Objects.requireNonNull(type.payloadClass.cast(value));
            queue.add(new Pending(this, type, value, occurredTick, ++sequence, generation));
        }

        /**
         * Subscribes to an event, optionally from one device. Retained values are queued for replay
         * during the next dispatch.
         *
         * @param type event type
         * @param source device ID filter, or {@code null} for all devices on this carriage
         * @param callback server-thread callback, called during dispatch
         * @param <T> payload type
         * @return a subscription to close to unsubscribe early; closing the port also unsubscribes it
         * @throws IllegalStateException if this port has been disconnected
         */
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

        /**
         * Subscribes to an event from any device attached to this carriage.
         *
         * @param type event type
         * @param callback server-thread callback, called during dispatch
         * @param <T> payload type
         * @return a subscription owned by this port
         * @throws IllegalStateException if this port has been disconnected
         */
        public <T> AutoCloseable subscribe(Type<T> type, Consumer<Message<T>> callback) {
            return subscribe(type, null, callback);
        }

        /** Discards queued publications, retained samples and scheduled replays from this port. */
        public void invalidate() {
            generation++;
            queue.removeIf(p -> p.source == this);
            latest.entrySet().removeIf(e -> e.getKey().source.equals(id));
            replays.removeIf(r -> r.state.source == this);
        }

        /**
         * Discards queued messages, retained samples and scheduled replays from this port for one type.
         *
         * @param type event type to discard
         */
        public void discardQueued(Type<?> type) {
            Objects.requireNonNull(type);
            queue.removeIf(p -> p.source == this && p.type.equals(type));
            latest.remove(new Key(type, id));
            replays.removeIf(r -> r.state.source == this && r.state.type.equals(type));
        }

        /** Detaches the port, drops its pending and retained events and closes its subscriptions. */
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

    /**
     * Delivers scheduled replays and then queued events. Events emitted by callbacks are queued for
     * the next dispatch.
     *
     * @param tick server tick recorded as the receipt time
     * @throws IllegalStateException if called recursively
     */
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
