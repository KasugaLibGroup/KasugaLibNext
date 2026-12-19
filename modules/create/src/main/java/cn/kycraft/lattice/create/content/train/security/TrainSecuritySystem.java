package cn.kycraft.lattice.create.content.train.security;

import cn.kycraft.lattice.create.compat.createconsist.*;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Registers train devices and manages signal acquisition separately for each stable carriage.
 * Obtain the instance through {@link TrainDeviceManager#security()} and use its connections
 * on the server thread.
 */
public final class TrainSecuritySystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainSecuritySystem.Capability> {
    public static final TrainDeviceSystemType<TrainSecuritySystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_security"),
                    TrainSecuritySystem::new);

    public record ProviderStatus(UUID id, String label, boolean selected, boolean bypassed) {}

    /**
     * Selects a passive event endpoint or a candidate source of train acquisition data.
     *
     * @param label display label for this device
     * @param provider acquisition provider, or {@code null} for an event endpoint
     */
    public record Capability(String label, TrainSignalProvider provider) {
        /**
         * Creates a capability for a device that publishes or subscribes to carriage events.
         *
         * @param label display label for this endpoint
         * @return endpoint capability
         */
        public static Capability endpoint(String label) {
            return new Capability(label, null);
        }
    }

    private static final class Context {
        final UUID id;
        final CarriageEventBus bus;
        final Map<UUID, DeviceConnection> devices = new LinkedHashMap<>();
        final Set<UUID> bypassed = new HashSet<>();
        UUID selected;
        TrainSecuritySystem owner;
        CarriageEventBus.Port control;
        long lastSample = Long.MIN_VALUE;
        long tick = Long.MIN_VALUE;

        Context(UUID id) {
            this.id = id;
            bus = new CarriageEventBus(id);
        }
    }

    private final Map<UUID, Context> contexts = new LinkedHashMap<>();
    // Serialized selections are not live bus contexts until a current carriage claims them.
    private final Map<UUID, CompoundTag> pendingRestore = new LinkedHashMap<>();

    public TrainSecuritySystem(TrainDeviceManager manager) {
        super(manager);
    }

    private Context context(TrainDeviceLocation location) {
        Objects.requireNonNull(location);
        Context c = contexts.get(location.carriageId());
        if (manager != null && manager.getTrain() != null) {
            var train = manager.getTrain();
            if (!train.id.equals(location.trainId())
                    || location.carriageIndex() >= train.carriages.size())
                throw new IllegalArgumentException("Stale train location");
            var carriage = train.carriages.get(location.carriageIndex());
            if (!(carriage instanceof CarriageIdentity identity)
                    || !location.carriageId().equals(identity.lattice$carriageId()))
                throw new IllegalArgumentException("Stale carriage location");
            var store = ((CarriageDeviceState) carriage).lattice$deviceState();
            c =
                    store.get(
                            "Security",
                            () -> {
                                Context result = contexts.get(location.carriageId());
                                return result == null
                                        ? readContext(
                                                location.carriageId(), store.saved("Security"))
                                        : result;
                            });
            Context savedContext = c;
            store.persist("Security", () -> writeContext(savedContext));
        }
        if (c == null) c = new Context(location.carriageId());
        CompoundTag restored = pendingRestore.remove(location.carriageId());
        if (restored != null) {
            c.selected = restored.hasUUID("Selected") ? restored.getUUID("Selected") : null;
            c.bypassed.clear();
            for (Tag entry : restored.getList("Bypassed", Tag.TAG_STRING))
                c.bypassed.add(UUID.fromString(entry.getAsString()));
            c.lastSample = Long.MIN_VALUE;
        }
        if (c.owner != this) {
            if (c.owner != null) {
                c.owner.contexts.remove(c.id);
                for (var d : List.copyOf(c.devices.values())) d.detach();
                c.bus.discardPending();
            }
            c.owner = this;
            contexts.put(c.id, c);
        }
        if (c.control == null || !c.control.active())
            c.control =
                    c.bus.attach(
                            location,
                            UUID.nameUUIDFromBytes(
                                    (c.id + "/tss")
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        else c.control.relocate(location);
        return c;
    }

    /**
     * Registers an endpoint or acquisition source for one carriage. An active matching
     * registration can be reused and its routing metadata refreshed.
     *
     * @param location current device position and route
     * @param id device identifier scoped to the carriage
     * @param capability endpoint or provider capability to register
     * @return the connection to close when the device detaches
     */
    @Override
    public DeviceConnection register(TrainDeviceLocation location, UUID id, Capability capability) {
        DeviceConnection connection = registerInternal(location, id, capability);
        connection.externallyRegistered = true;
        return connection;
    }

    /**
     * Acquires an internal bus publisher lease for {@code TrainCircuitSystem}. Releasing all
     * circuit leases closes the port only when no external endpoint registered the same device ID.
     */
    public DeviceConnection registerCircuitPublisher(TrainDeviceLocation location, UUID id) {
        DeviceConnection connection =
                registerInternal(location, id, Capability.endpoint("Circuit device"));
        connection.circuitPublishers++;
        return connection;
    }

    private DeviceConnection registerInternal(
            TrainDeviceLocation location, UUID id, Capability capability) {
        Context c = context(location);
        var old = c.devices.get(id);
        if (old != null
                && old.active()
                && old.location().equals(location)
                && old.location().trainId().equals(location.trainId())
                && (old.capability.equals(capability)
                        || (old.capability.provider() == null && capability.provider() == null))) {
            old.port.relocate(location);
            return old;
        }
        if (old != null) old.close();
        var result = new DeviceConnection(c, capability, c.bus.attach(location, id));
        c.devices.put(id, result);
        return result;
    }

    /** Owns a device registration and its carriage event bus port. */
    public final class DeviceConnection implements ITrainDeviceRegistration.Connection {
        private final Context context;
        private final Capability capability;
        private final CarriageEventBus.Port port;
        private boolean externallyRegistered;
        private int circuitPublishers;

        private DeviceConnection(Context c, Capability capability, CarriageEventBus.Port port) {
            this.context = c;
            this.capability = capability;
            this.port = port;
        }

        public TrainDeviceLocation location() {
            return port.location();
        }

        public UUID deviceId() {
            return port.deviceId();
        }

        public boolean active() {
            return port.active() && context.owner == TrainSecuritySystem.this;
        }

        public void relocate(TrainDeviceLocation next) {
            if (!active()) throw new IllegalStateException("Stale device connection");
            if (TrainSecuritySystem.this.context(next) != context)
                throw new IllegalArgumentException("Wrong carriage");
            port.relocate(next);
        }

        public void releaseCircuitPublisher(CarriageEventBus.Type<?> controlEventType) {
            if (!active()) return;
            if (controlEventType != null) port.discardQueued(controlEventType);
            if (circuitPublishers > 0) circuitPublishers--;
            if (circuitPublishers == 0 && !externallyRegistered) {
                close();
            }
        }

        public <T> AutoCloseable subscribe(
                CarriageEventBus.Type<T> type,
                UUID source,
                java.util.function.Consumer<CarriageEventBus.Message<T>> listener) {
            return port.subscribe(type, source, listener);
        }

        public <T> AutoCloseable subscribe(
                CarriageEventBus.Type<T> type,
                java.util.function.Consumer<CarriageEventBus.Message<T>> listener) {
            return port.subscribe(type, listener);
        }

        /**
         * Queues an event on this carriage. Speed, vehicle model and insulated-joint data are
         * accepted from the selected acquisition provider while it is active and enabled.
         *
         * @param type event type
         * @param value payload matching the type
         * @param tick server tick when the event originated
         * @param <T> payload type
         * @throws IllegalStateException if the connection is stale
         */
        public <T> void emit(CarriageEventBus.Type<T> type, T value, long tick) {
            if (!active()) throw new IllegalStateException("Stale device connection");
            boolean acquisition =
                    type.equals(TrainInputEvents.SPEED)
                            || type.equals(TrainInputEvents.MODEL)
                            || type.equals(TrainInputEvents.JOINT)
                            || type.equals(TrainInputEvents.JOINT_LEVEL);
            if (acquisition
                    && (capability.provider() == null
                            || !deviceId().equals(context.selected)
                            || context.bypassed.contains(deviceId()))) return;
            if (type.equals(TrainInputEvents.SPEED)) {
                context.lastSample = tick;
                context.control.emit(
                        TrainInputEvents.VALIDITY,
                        new TrainInputEvents.SourceValidity(context.selected, true, ""),
                        tick);
            }
            port.emit(type, value, tick);
        }

        private void detach() {
            port.close();
            context.devices.remove(deviceId(), this);
            if (capability.provider() != null) capability.provider().resetTransientInput();
        }

        public void close() {
            if (!active()) return;
            boolean selected = deviceId().equals(context.selected);
            detach();
            if (selected) invalidate(context, "采集设备离线");
        }
    }

    private void invalidate(Context c, String reason) {
        invalidate(c, c.selected, reason);
    }

    private void invalidate(Context c, UUID reportedSelection, String reason) {
        var old = c.devices.get(c.selected);
        if (old != null) {
            old.port.invalidate();
            if (old.capability.provider() != null) old.capability.provider().resetTransientInput();
        }
        c.lastSample = Long.MIN_VALUE;
        c.control.emit(
                TrainInputEvents.VALIDITY,
                new TrainInputEvents.SourceValidity(reportedSelection, false, reason),
                c.tick);
    }

    public List<ProviderStatus> providers(TrainDeviceLocation l) {
        Context c = context(l);
        return c.devices.values().stream()
                .filter(d -> d.capability.provider() != null)
                .map(
                        d ->
                                new ProviderStatus(
                                        d.deviceId(),
                                        d.capability.label(),
                                        d.deviceId().equals(c.selected),
                                        c.bypassed.contains(d.deviceId())))
                .toList();
    }

    public void selectProvider(TrainDeviceLocation l, UUID id) {
        Context c = context(l);
        var d = c.devices.get(id);
        if (d == null || d.capability.provider() == null)
            throw new IllegalArgumentException("Unknown provider");
        invalidate(c, "采集来源切换");
        c.selected = id;
        d.capability.provider().resetTransientInput();
        invalidate(c, "等待新采样");
    }

    public void releaseProvider(TrainDeviceLocation l) {
        Context c = context(l);
        invalidate(c, null, "未选择采集来源");
        c.selected = null;
    }

    public void setBypassed(TrainDeviceLocation l, UUID id, boolean value) {
        Context c = context(l);
        if (!c.devices.containsKey(id)) throw new IllegalArgumentException("Unknown provider");
        if (value) c.bypassed.add(id);
        else c.bypassed.remove(id);
        if (id.equals(c.selected)) invalidate(c, "采集来源旁路变更");
    }

    /** Existing TDS barrier now only delivers already-published inputs; it never polls devices. */
    public void sample(long tick) {
        if (!pendingRestore.isEmpty() && manager != null && manager.getTrain() != null) {
            boolean reliable =
                    manager.getTrain().carriages.stream()
                            .allMatch(
                                    carriage ->
                                            carriage instanceof CarriageIdentity identity
                                                    && identity.lattice$carriageId() != null);
            // A restored train can reach its control phase before any device has been scanned.
            // Claim only actual current carriages, attaching their control ports before dispatch.
            onConsistObserved(reliable, null);
        }
        for (Context c : List.copyOf(contexts.values())) {
            c.tick = tick;
            c.bus.dispatch(tick);
            if (c.lastSample != tick) {
                invalidate(c, "本tick无有效速度采样");
                c.bus.dispatch(tick);
            }
        }
    }

    /** Native body unload closes live ports without deleting persistent source selection. */
    public void disconnect(TrainDeviceLocation location) {
        Context c = contexts.get(location.carriageId());
        if (c == null || c.owner != this) return;
        for (var connection : List.copyOf(c.devices.values())) connection.detach();
        c.bus.discardPending();
        c.lastSample = Long.MIN_VALUE;
    }

    public long currentTick(TrainDeviceLocation location) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && server.overworld() != null
                ? server.overworld().getGameTime()
                : Math.max(0, context(location).tick);
    }

    public void dispatch(TrainDeviceLocation location, long tick) {
        context(location).bus.dispatch(tick);
    }

    private Context single() {
        if (contexts.size() != 1)
            throw new IllegalStateException("Explicit carriage location required");
        return contexts.values().iterator().next();
    }

    private TrainDeviceLocation singleLocation() {
        return single().control.location();
    }

    public void removeProvider(UUID id) {
        var d = single().devices.get(id);
        if (d != null) d.close();
    }

    public void selectProvider(UUID id) {
        selectProvider(singleLocation(), id);
    }

    public void releaseProvider() {
        releaseProvider(singleLocation());
    }

    public void setBypassed(UUID id, boolean v) {
        setBypassed(singleLocation(), id, v);
    }

    public List<ProviderStatus> providers() {
        return providers(singleLocation());
    }

    private void retire(Context c) {
        if (c.owner != null && c.owner != this) return;
        for (var device : List.copyOf(c.devices.values())) device.detach();
        c.bus.discardPending();
        if (c.control != null) c.control.close();
        c.control = null;
        c.owner = null;
    }

    @Override
    public void onConsistObserved(boolean reliable, TrainAssemblyChanged change) {
        if (!reliable || manager == null || manager.getTrain() == null) return;
        var train = manager.getTrain();
        for (int i = 0; i < train.carriages.size(); i++)
            if (train.carriages.get(i) instanceof CarriageIdentity identity
                    && identity.lattice$carriageId() != null)
                context(
                        new TrainDeviceLocation(
                                train.id,
                                i,
                                identity.lattice$carriageId(),
                                net.minecraft.core.BlockPos.ZERO));
        for (var entry : List.copyOf(contexts.entrySet()))
            if (train.carriages.stream()
                    .noneMatch(
                            c ->
                                    c instanceof CarriageIdentity identity
                                            && entry.getKey()
                                                    .equals(identity.lattice$carriageId()))) {
                retire(entry.getValue());
                contexts.remove(entry.getKey());
            }
        pendingRestore
                .keySet()
                .removeIf(
                        id ->
                                train.carriages.stream()
                                        .noneMatch(
                                                carriage ->
                                                        carriage
                                                                        instanceof
                                                                        CarriageIdentity identity
                                                                && id.equals(
                                                                        identity
                                                                                .lattice$carriageId())));
    }

    private static CompoundTag writeContext(Context c) {
        CompoundTag t = new CompoundTag();
        t.putUUID("CarriageId", c.id);
        if (c.selected != null) t.putUUID("Selected", c.selected);
        ListTag bypass = new ListTag();
        for (UUID id : c.bypassed) bypass.add(StringTag.valueOf(id.toString()));
        t.put("Bypassed", bypass);
        return t;
    }

    private static Context readContext(UUID id, CompoundTag t) {
        Context c = new Context(id);
        c.selected = t.hasUUID("Selected") ? t.getUUID("Selected") : null;
        for (Tag v : t.getList("Bypassed", Tag.TAG_STRING))
            c.bypassed.add(UUID.fromString(v.getAsString()));
        return c;
    }

    @Override
    protected void writeData(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Context c : contexts.values()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("CarriageId", c.id);
            if (c.selected != null) t.putUUID("Selected", c.selected);
            ListTag bypass = new ListTag();
            for (UUID id : c.bypassed) bypass.add(StringTag.valueOf(id.toString()));
            t.put("Bypassed", bypass);
            list.add(t);
        }
        for (var entry : pendingRestore.entrySet())
            if (!contexts.containsKey(entry.getKey())) list.add(entry.getValue().copy());
        tag.put("Carriages", list);
    }

    @Override
    protected void readData(CompoundTag tag, int version) {
        for (Context c : List.copyOf(contexts.values())) retire(c);
        contexts.clear();
        pendingRestore.clear();
        for (Tag entry : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            pendingRestore.put(saved.getUUID("CarriageId"), saved.copy());
        }
    }
}
