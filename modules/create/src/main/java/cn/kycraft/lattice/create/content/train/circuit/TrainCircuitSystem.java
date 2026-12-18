package cn.kycraft.lattice.create.content.train.circuit;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** One train-registered system, isolated circuit state for each stable carriage. */
public final class TrainCircuitSystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainCircuitSystem.Capability> {
    public static final TrainDeviceSystemType<TrainCircuitSystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_circuit"),
                    TrainCircuitSystem::new);

    public enum TractionMode {
        LATTICE,
        NATIVE
    }

    public enum Role {
        CAB,
        MONITOR
    }

    public record CabInput(
            CabCommand.Reverser reverser,
            double traction,
            double brakeI,
            double brakeD,
            boolean emergency) {
        public CabInput {
            new CabCommand(reverser, traction, brakeI, brakeD);
        }

        public static CabInput idle() {
            return new CabInput(CabCommand.Reverser.NEUTRAL, 0, 0, 0, false);
        }
    }

    public record MonitorOutput(boolean tractionBlocked, double minimumBrake, boolean emergency) {
        public MonitorOutput {
            if (!Double.isFinite(minimumBrake) || minimumBrake < 0 || minimumBrake > 1)
                throw new IllegalArgumentException("brake");
        }

        public static MonitorOutput clear() {
            return new MonitorOutput(false, 0, false);
        }
    }

    public record DeviceStatus(
            UUID id,
            String label,
            Role role,
            boolean bypassed,
            boolean selected,
            boolean connected) {}

    public record Resolution(
            boolean controlled,
            TractionMode mode,
            CabCommand command,
            boolean emergency,
            boolean tractionBlocked,
            List<UUID> activeMonitors) {}

    public record Capability(String label, Role role) {}

    public record CarriageOutput(UUID carriageId, Resolution resolution) {}

    public record CabPlacement(UUID id, TrainDeviceLocation location, net.minecraft.core.Direction facing) {}

    /** Only the selected, connected cab in this carriage; placement is independent of handles. */
    public Optional<CabPlacement> selectedCab(TrainDeviceLocation location) {
        Context context = context(location);
        var device = context.devices.get(context.selected);
        if (device == null || !device.connected || context.bypassed.contains(device.id))
            return Optional.empty();
        return Optional.ofNullable(placements.get(device.id));
    }

    public List<CabPlacement> cabPlacements(TrainDeviceLocation location) {
        Context context = context(location);
        return context.devices.values().stream()
                .filter(d -> d.connected && d.role == Role.CAB)
                .map(d -> placements.get(d.id)).filter(Objects::nonNull)
                .filter(p -> p.location().carriageId().equals(location.carriageId())).toList();
    }

    private final Map<UUID, CabPlacement> placements = new HashMap<>();
    private final Map<UUID, CabConnection> cabOwners = new HashMap<>();

    private final Map<UUID, Context> contexts = new LinkedHashMap<>();
    private final Map<UUID, CompoundTag> pendingRestore = new LinkedHashMap<>();
    private final Map<UUID, TrainDeviceLocation> locations = new HashMap<>();
    private final Context detached = new Context();
    private Resolution execution = detached.resolution();

    public TrainCircuitSystem(TrainDeviceManager manager) {
        super(manager);
    }

    private Context context(TrainDeviceLocation location) {
        Objects.requireNonNull(location);
        if (manager != null && manager.getTrain() != null) {
            var train = manager.getTrain();
            if (!train.id.equals(location.trainId())
                    || location.carriageIndex() >= train.carriages.size())
                throw new IllegalArgumentException("Stale train location");
            var carriage = train.carriages.get(location.carriageIndex());
            if (!(carriage instanceof CarriageIdentity identity)
                    || !location.carriageId().equals(identity.lattice$carriageId()))
                throw new IllegalArgumentException("Stale carriage location");
            var store =
                    ((cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState) carriage)
                            .lattice$deviceState();
            Context context =
                    store.get(
                            "Circuit",
                            () -> {
                                Context result = contexts.get(location.carriageId());
                                if (result == null) {
                                    result = new Context();
                                    var saved = store.saved("Circuit");
                                    if (!saved.isEmpty()) result.readData(saved, 0);
                                }
                                return result;
                            });
            store.persist(
                    "Circuit",
                    () -> {
                        var tag = new CompoundTag();
                        context.writeData(tag);
                        return tag;
                    });
            if (context.owner != this) {
                if (context.owner != null) {
                    context.owner.contexts.remove(location.carriageId());
                    context.epoch++;
                }
                context.owner = this;
                contexts.put(location.carriageId(), context);
            }
        }
        Context result = contexts.computeIfAbsent(location.carriageId(), id -> new Context());
        CompoundTag restored = pendingRestore.remove(location.carriageId());
        if (restored != null) result.readData(restored, 0);
        return result;
    }

    private Context single() {
        if (contexts.isEmpty() && (manager == null || manager.getTrain() == null)) return detached;
        if (contexts.size() != 1)
            throw new IllegalStateException("Explicit carriage location required");
        return contexts.values().iterator().next();
    }

    @Override
    public ITrainDeviceRegistration.Connection register(
            TrainDeviceLocation location, UUID id, Capability capability) {
        return capability.role() == Role.CAB
                ? registerCab(location, id, capability.label())
                : registerMonitor(location, id, capability.label());
    }

    public CabConnection registerCab(TrainDeviceLocation location, UUID id, String label) {
        Context c = context(location);
        locations.put(id, location);
        connectBus(c, location);
        return new CabConnection(location, id, c, c.registerCab(id, label));
    }

    public MonitorConnection registerMonitor(TrainDeviceLocation location, UUID id, String label) {
        Context c = context(location);
        locations.put(id, location);
        connectBus(c, location);
        return new MonitorConnection(location, id, c, c.registerMonitor(id, label));
    }

    private void connectBus(Context c, TrainDeviceLocation location) {
        if (manager == null || manager.getTrain() == null) return;
        c.location = location;
        if (c.receiver != null && c.receiver.active()) return;
        c.receiver =
                manager.security()
                        .register(
                                location,
                                UUID.nameUUIDFromBytes(
                                        (location.carriageId() + "/tcs")
                                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                                TrainSecuritySystem.Capability.endpoint("TCS"));
        long epoch = c.epoch;
        c.receiver.subscribe(
                cn.kycraft.lattice.create.content.train.security.TrainInputEvents.SPEED,
                message -> c.observeSpeed(message.payload().metersPerSecond() / 20));
        c.receiver.subscribe(
                cn.kycraft.lattice.create.content.train.security.TrainInputEvents.VALIDITY,
                message -> {
                    if (!message.payload().valid() && nativeSpeedRequired())
                        c.observeSpeed(Double.NaN);
                });
        c.receiver.subscribe(
                TrainControlEvents.CAB,
                message -> {
                    var d = c.devices.get(message.sourceId());
                    if (c.owner == this
                            && c.epoch == epoch
                            && d != null
                            && d.connected
                            && d.role == Role.CAB) d.input = message.payload();
                });
        c.receiver.subscribe(
                TrainControlEvents.CONSTRAINT,
                message -> {
                    var d = c.devices.get(message.sourceId());
                    if (c.owner == this
                            && c.epoch == epoch
                            && d != null
                            && d.connected
                            && d.role == Role.MONITOR) d.output = message.payload();
                });
    }

    private TrainSecuritySystem.DeviceConnection publisher(TrainDeviceLocation location, UUID id) {
        return location == null || manager == null || manager.getTrain() == null
                ? null
                : manager.security()
                        .register(
                                location,
                                id,
                                TrainSecuritySystem.Capability.endpoint("Circuit device"));
    }

    public CabConnection registerCab(UUID id, String label) {
        Context c = single();
        return new CabConnection(null, id, c, c.registerCab(id, label));
    }

    public MonitorConnection registerMonitor(UUID id, String label) {
        Context c = single();
        return new MonitorConnection(null, id, c, c.registerMonitor(id, label));
    }

    public final class CabConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.CabConnection delegate;
        private final TrainSecuritySystem.DeviceConnection publisher;
        private CabInput pending;
        private boolean closed;

        private CabConnection(TrainDeviceLocation l, UUID id, Context c, Context.CabConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            publisher = publisher(l, id);
            cabOwners.put(id, this);
        }

        public TrainDeviceLocation location() {
            return location;
        }

        public UUID deviceId() {
            return id;
        }

        public void placement(net.minecraft.core.Direction facing) {
            if (!closed && cabOwners.get(id) == this && epoch == context.epoch && location != null)
                placements.put(id, new CabPlacement(id, location, Objects.requireNonNull(facing)));
        }

        public void submit(CabInput input) {
            if (closed || cabOwners.get(id) != this || epoch != context.epoch) return;
            pending = Objects.requireNonNull(input);
            if (publisher == null) delegate.submit(input);
            else if (publisher.active())
                publisher.emit(
                        TrainControlEvents.CAB, input, manager.security().currentTick(location));
        }

        public void close() {
            if (cabOwners.remove(id, this)) {
                placements.remove(id);
            } else {
                closed = true;
                return;
            }
            if (!closed && epoch == context.epoch && (publisher == null || publisher.active())) {
                // Removal must retain an emergency submitted in this phase even though closing
                // the physical port discards its pending messages.
                if (pending != null) delegate.submit(pending);
                delegate.close();
                if (publisher != null) publisher.close();
            }
            closed = true;
        }
    }

    public final class MonitorConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.MonitorConnection delegate;
        private final TrainSecuritySystem.DeviceConnection publisher;
        private MonitorOutput pending;
        private boolean closed;

        private MonitorConnection(
                TrainDeviceLocation l, UUID id, Context c, Context.MonitorConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            publisher = publisher(l, id);
        }

        public TrainDeviceLocation location() {
            return location;
        }

        public UUID deviceId() {
            return id;
        }

        public void drive(MonitorOutput output) {
            if (closed || epoch != context.epoch) return;
            pending = Objects.requireNonNull(output);
            if (publisher == null) delegate.drive(output);
            else if (publisher.active())
                publisher.emit(
                        TrainControlEvents.CONSTRAINT,
                        output,
                        manager.security().currentTick(location));
        }

        public void close() {
            if (!closed && epoch == context.epoch && (publisher == null || publisher.active())) {
                if (pending != null) delegate.drive(pending);
                delegate.close();
                if (publisher != null) publisher.close();
            }
            closed = true;
        }
    }

    public void selectCab(TrainDeviceLocation l, UUID id) {
        context(l).selectCab(id);
    }

    public void releaseCab(TrainDeviceLocation l) {
        context(l).releaseCab();
    }

    public void setBypassed(TrainDeviceLocation l, UUID id, boolean value) {
        context(l).setBypassed(id, value);
    }

    public void setTractionMode(TrainDeviceLocation l, TractionMode value) {
        context(l).setTractionMode(value);
    }

    public void selectProfile(TrainDeviceLocation l, ResourceLocation id) {
        context(l).selectProfile(id);
    }

    public ResourceLocation profileId(TrainDeviceLocation l) {
        return context(l).profileId();
    }

    public TractionMode tractionMode(TrainDeviceLocation l) {
        return context(l).tractionMode();
    }

    public void resetEmergency(TrainDeviceLocation l) {
        context(l).resetEmergency();
    }

    public List<DeviceStatus> devices(TrainDeviceLocation l) {
        return context(l).devices();
    }

    public Resolution resolution(TrainDeviceLocation l) {
        return context(l).resolution();
    }

    public void selectCab(UUID id) {
        single().selectCab(id);
    }

    public void releaseCab() {
        single().releaseCab();
    }

    public void setBypassed(UUID id, boolean value) {
        single().setBypassed(id, value);
    }

    public void setTractionMode(TractionMode value) {
        single().setTractionMode(value);
    }

    public void selectProfile(ResourceLocation id) {
        single().selectProfile(id);
    }

    public ResourceLocation profileId() {
        return single().profileId();
    }

    public TractionMode tractionMode() {
        return single().tractionMode();
    }

    public void resetEmergency() {
        single().resetEmergency();
    }

    public List<DeviceStatus> devices() {
        return single().devices();
    }

    private boolean nativeSpeedRequired() {
        return manager != null
                && manager.getTrain() != null
                && (cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier.owns(manager.getTrain())
                        || cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter
                                .isLoconauticsShadow(manager.getTrain()));
    }

    public void observeSpeed(double speed) {
        double actual = nativeSpeedRequired() ? Double.NaN : speed;
        detached.observeSpeed(actual);
        contexts.values().forEach(c -> c.observeSpeed(actual));
    }

    public void observeSpeed(TrainDeviceLocation l, double speed) {
        context(l).observeSpeed(speed);
    }

    public List<CarriageOutput> outputs() {
        return contexts.entrySet().stream()
                .map(e -> new CarriageOutput(e.getKey(), e.getValue().resolution()))
                .toList();
    }

    public boolean sharedExecutionConflict() {
        return outputs().stream().filter(o -> o.resolution().controlled()).count() > 1;
    }

    public Resolution resolution() {
        return execution;
    }

    /** Shared native backend executes only an unambiguous single controlling carriage. */
    public Resolution resolve() {
        if (!pendingRestore.isEmpty() && manager != null && manager.getTrain() != null) {
            boolean reliable =
                    manager.getTrain().carriages.stream()
                            .allMatch(
                                    carriage ->
                                            carriage instanceof CarriageIdentity identity
                                                    && identity.lattice$carriageId() != null);
            onConsistObserved(reliable, null);
        }
        if (contexts.isEmpty()) {
            execution = detached.resolve();
            return execution;
        }
        var outputs = new ArrayList<Resolution>();
        for (var c : List.copyOf(contexts.values())) {
            if (c.receiver != null && c.receiver.active())
                manager.security().dispatch(c.location, manager.security().currentTick(c.location));
            var r = c.resolve();
            if (c.receiver != null && c.receiver.active())
                c.receiver.emit(
                        TrainControlEvents.RESOLUTION,
                        r,
                        manager.security().currentTick(c.location));
            if (r.controlled()) outputs.add(r);
        }
        execution =
                outputs.size() == 1
                        ? outputs.getFirst()
                        : new Resolution(
                                false,
                                TractionMode.NATIVE,
                                new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                                false,
                                false,
                                List.of());
        return execution;
    }

    @Override
    public void onConsistObserved(boolean reliable, TrainAssemblyChanged change) {
        if (!reliable || manager == null || manager.getTrain() == null) return;
        var train = manager.getTrain();
        for (int i = 0; i < train.carriages.size(); i++) {
            var carriage = train.carriages.get(i);
            if (carriage instanceof CarriageIdentity identity
                    && identity.lattice$carriageId() != null)
                context(
                        new TrainDeviceLocation(
                                train.id,
                                i,
                                identity.lattice$carriageId(),
                                net.minecraft.core.BlockPos.ZERO));
        }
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

    private void retire(Context context) {
        if (context.owner != null && context.owner != this) return;
        context.epoch++;
        if (context.receiver != null) context.receiver.close();
        context.receiver = null;
        context.owner = null;
    }

    @Override
    protected void writeData(CompoundTag tag) {
        ListTag list = new ListTag();
        for (var e : contexts.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("CarriageId", e.getKey());
            e.getValue().writeData(t);
            list.add(t);
        }
        for (var entry : pendingRestore.entrySet())
            if (!contexts.containsKey(entry.getKey())) list.add(entry.getValue().copy());
        tag.put("Carriages", list);
        if (contexts.isEmpty() && pendingRestore.isEmpty()) detached.writeData(tag);
    }

    @Override
    protected void readData(CompoundTag tag, int version) {
        for (Context context : List.copyOf(contexts.values())) retire(context);
        contexts.clear();
        locations.clear();
        pendingRestore.clear();
        for (Tag entry : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            pendingRestore.put(saved.getUUID("CarriageId"), saved.copy());
        }
        if (pendingRestore.isEmpty()) detached.readData(tag, version);
        // Train deserialization may not have installed its carriages yet. No serialized
        // context is executable until the next real control phase resolves its ownership.
        execution =
                new Resolution(
                        false,
                        TractionMode.NATIVE,
                        new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                        false,
                        false,
                        List.of());
        if (manager == null || manager.getTrain() == null) resolve();
    }

    private static final class Context {
        TrainCircuitSystem owner;
        long epoch;
        TrainDeviceLocation location;
        TrainSecuritySystem.DeviceConnection receiver;

        private static final class Device {
            final UUID id;
            final String label;
            final Role role;
            CabInput input = CabInput.idle();
            MonitorOutput output = MonitorOutput.clear();
            boolean latched;
            boolean connected = true;

            Device(UUID id, String label, Role role) {
                this.id = id;
                this.label = label;
                this.role = role;
            }
        }

        private final Map<UUID, Device> devices = new LinkedHashMap<>();
        private final Set<UUID> bypassed = new HashSet<>();
        private boolean engaged;
        private ResourceLocation profileId = TrainCircuitProfiles.BASIC;
        private boolean profileEmergency;
        private MonitorOutput profileOutput = MonitorOutput.clear();
        private UUID selected;
        private TractionMode mode = TractionMode.LATTICE;
        private Resolution resolution =
                new Resolution(
                        false,
                        mode,
                        new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                        false,
                        false,
                        List.of());

        private Device register(UUID id, String label, Role role) {
            Objects.requireNonNull(id);
            Objects.requireNonNull(label);
            Device old = devices.get(id);
            if (old != null && old.role != role)
                throw new IllegalArgumentException("Device role changed");
            if (old != null && old.connected) return old;
            Device d = new Device(id, label, role);
            d.latched = old != null && old.latched;
            if (old != null) d.output = old.output;
            devices.put(id, d);
            return d;
        }

        public CabConnection registerCab(UUID id, String label) {
            return new CabConnection(register(id, label, Role.CAB));
        }

        public MonitorConnection registerMonitor(UUID id, String label) {
            return new MonitorConnection(register(id, label, Role.MONITOR));
        }

        public final class CabConnection implements AutoCloseable {
            private final Device device;

            private CabConnection(Device d) {
                device = d;
            }

            public void submit(CabInput input) {
                if (device.connected && devices.get(device.id) == device)
                    device.input = Objects.requireNonNull(input);
            }

            @Override
            public void close() {
                remove(device);
            }
        }

        public final class MonitorConnection implements AutoCloseable {
            private final Device device;

            private MonitorConnection(Device d) {
                device = d;
            }

            public void drive(MonitorOutput output) {
                if (device.connected && devices.get(device.id) == device)
                    device.output = Objects.requireNonNull(output);
            }

            @Override
            public void close() {
                remove(device);
            }
        }

        private void remove(Device d) {
            if (devices.get(d.id) != d || !d.connected) return;
            d.connected = false;
            if (d.role == Role.MONITOR
                    && (d.latched
                            || d.output.emergency()
                            || d.output.minimumBrake() > 0
                            || d.output.tractionBlocked())) {
                // Losing an active protection source is a fault, not permission to release the
                // brakes.
                d.latched = true;
                d.output = new MonitorOutput(true, d.output.minimumBrake(), true);
            } else if (d.role == Role.CAB && (d.latched || d.input.emergency())) {
                d.latched = true;
                d.input = CabInput.idle();
            } else devices.remove(d.id, d);
            if (Objects.equals(selected, d.id)) selected = null;
        }

        public void selectCab(UUID id) {
            Device d = devices.get(id);
            if (d == null || d.role != Role.CAB || !d.connected)
                throw new IllegalArgumentException("Unknown cab");
            selected = id;
            engaged = true;
        }

        public void releaseCab() {
            selected = null;
        }

        public void setBypassed(UUID id, boolean value) {
            if (!devices.containsKey(id)) throw new IllegalArgumentException("Unknown device");
            if (value) bypassed.add(id);
            else bypassed.remove(id);
        }

        public void setTractionMode(TractionMode value) {
            mode = Objects.requireNonNull(value);
            engaged = true;
        }

        public void selectProfile(ResourceLocation id) {
            TrainCircuitProfiles.get(id);
            profileId = id;
        }

        public ResourceLocation profileId() {
            return profileId;
        }

        public TractionMode tractionMode() {
            return mode;
        }

        /** A source must withdraw its emergency level before its latch can be reset. */
        private double speed = Double.NaN;

        /** Existing explicit speed observation, in blocks/tick. No sensor access. */
        public void observeSpeed(double speed) {
            this.speed = speed;
        }

        public void resetEmergency() {
            if (!Double.isFinite(speed) || Math.abs(speed) > 1e-6) return;
            Device cab = devices.get(selected);
            if (cab != null && cab.input.traction() != 0) return;
            for (Device d : devices.values()) {
                if (!d.connected) {
                    d.latched = false;
                    d.output = MonitorOutput.clear();
                    d.input = CabInput.idle();
                } else if (!(d.role == Role.CAB ? d.input.emergency() : d.output.emergency()))
                    d.latched = false;
            }
            if (!profileOutput.emergency()) profileEmergency = false;
        }

        public List<DeviceStatus> devices() {
            return devices.values().stream()
                    .map(
                            d ->
                                    new DeviceStatus(
                                            d.id,
                                            d.label,
                                            d.role,
                                            bypassed.contains(d.id),
                                            Objects.equals(selected, d.id),
                                            d.connected))
                    .toList();
        }

        public Resolution resolution() {
            return resolution;
        }

        /** Called once after all input/monitor phases. No world or vehicle reads occur here. */
        public Resolution resolve() {
            Device cab = devices.get(selected);
            boolean selectedCab = cab != null && cab.connected && !bypassed.contains(cab.id);
            CabInput input = selectedCab ? cab.input : CabInput.idle();
            double brake = input.brakeD();
            boolean emergency = false, blocked = false;
            List<UUID> active = new ArrayList<>();
            List<MonitorOutput> monitorInputs = new ArrayList<>();
            for (Device d : devices.values()) {
                boolean level = d.role == Role.CAB ? d.input.emergency() : d.output.emergency();
                d.latched |= level;
                if (bypassed.contains(d.id)) continue;
                if (d.role == Role.CAB) {
                    emergency |= d.latched;
                    continue;
                }
                monitorInputs.add(d.output);
                emergency |= d.latched;
                blocked |= d.output.tractionBlocked();
                brake = Math.max(brake, d.output.minimumBrake());
                if (d.latched || d.output.tractionBlocked() || d.output.minimumBrake() > 0)
                    active.add(d.id);
            }
            profileOutput =
                    Objects.requireNonNull(
                            TrainCircuitProfiles.get(profileId)
                                    .additionalConstraints(input, List.copyOf(monitorInputs)));
            profileEmergency |= profileOutput.emergency();
            emergency |= profileEmergency;
            blocked |= profileOutput.tractionBlocked();
            brake = Math.max(brake, profileOutput.minimumBrake());
            if (emergency) {
                brake = 1;
                blocked = true;
            }
            if (brake > 0 || input.brakeI() > 0) blocked = true;
            engaged |= selectedCab || !active.isEmpty() || emergency || blocked || brake > 0;
            boolean controlled = engaged;
            resolution =
                    new Resolution(
                            controlled,
                            mode,
                            new CabCommand(
                                    input.reverser(),
                                    blocked ? 0 : input.traction(),
                                    input.brakeI(),
                                    brake),
                            emergency,
                            blocked,
                            List.copyOf(active));
            return resolution;
        }

        void writeData(CompoundTag tag) {
            tag.putString("TractionMode", mode.name());
            tag.putBoolean("Engaged", engaged);
            tag.putString("Profile", profileId.toString());
            tag.putBoolean("ProfileEmergency", profileEmergency);
            if (selected != null) tag.putUUID("SelectedCab", selected);
            ListTag settings = new ListTag();
            Set<UUID> ids = new HashSet<>(bypassed);
            devices.values().forEach(d -> ids.add(d.id));
            for (UUID id : ids) {
                Device d = devices.get(id);
                CompoundTag t = new CompoundTag();
                t.putUUID("Id", id);
                t.putBoolean("Bypassed", bypassed.contains(id));
                t.putBoolean("Emergency", d != null && d.latched);
                if (d != null) {
                    t.putString("Label", d.label);
                    t.putString("Role", d.role.name());
                    t.putBoolean("TractionBlocked", d.output.tractionBlocked());
                    t.putDouble("MinimumBrake", d.output.minimumBrake());
                    t.putBoolean("RequestedEmergency", d.output.emergency());
                }
                settings.add(t);
            }
            tag.put("Devices", settings);
        }

        void readData(CompoundTag tag, int version) {
            devices.clear();
            bypassed.clear();
            mode =
                    tag.contains("TractionMode")
                            ? TractionMode.valueOf(tag.getString("TractionMode"))
                            : TractionMode.LATTICE;
            engaged = tag.getBoolean("Engaged");
            profileId =
                    tag.contains("Profile")
                            ? ResourceLocation.parse(tag.getString("Profile"))
                            : TrainCircuitProfiles.BASIC;
            TrainCircuitProfiles.get(profileId);
            profileEmergency = tag.getBoolean("ProfileEmergency");
            profileOutput = MonitorOutput.clear();
            selected = tag.hasUUID("SelectedCab") ? tag.getUUID("SelectedCab") : null;
            for (Tag entry : tag.getList("Devices", Tag.TAG_COMPOUND)) {
                CompoundTag t = (CompoundTag) entry;
                UUID id = t.getUUID("Id");
                if (t.getBoolean("Bypassed")) bypassed.add(id);
                if (t.contains("Role")) {
                    Device d =
                            new Device(id, t.getString("Label"), Role.valueOf(t.getString("Role")));
                    d.connected = false;
                    d.latched = t.getBoolean("Emergency");
                    d.output =
                            new MonitorOutput(
                                    t.getBoolean("TractionBlocked"),
                                    t.getDouble("MinimumBrake"),
                                    t.getBoolean("RequestedEmergency"));
                    devices.put(id, d);
                }
            }
            resolve();
        }
    }
}
