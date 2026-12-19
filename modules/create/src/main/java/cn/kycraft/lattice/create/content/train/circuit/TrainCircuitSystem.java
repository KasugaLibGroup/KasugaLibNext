package cn.kycraft.lattice.create.content.train.circuit;

import com.mojang.logging.LogUtils;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;

/**
 * Resolves cab inputs and monitoring constraints in isolated circuits keyed by stable carriage ID.
 * Obtain the train's instance from {@link TrainDeviceManager#circuit()} and manage its connections
 * on the server thread.
 */
public final class TrainCircuitSystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainCircuitSystem.Capability> {
    private static final Logger LOGGER = LogUtils.getLogger();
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

    public record ArbitratedInput(boolean cabAuthority, Resolution resolution) {}

    public static Resolution uncontrolledResolution() {
        return new Resolution(
                false,
                TractionMode.NATIVE,
                new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                false,
                false,
                List.of());
    }

    /**
     * Combines multiple carriage/body resolutions into one shared actuator/consist resolution:
     * suppresses traction when cab authority is ambiguous, while OR-ing {@code emergency} and
     * {@code tractionBlocked} and taking the maximum {@code brakeD} demand across all controlled
     * inputs.
     */
    public static Resolution combineResolutions(List<ArbitratedInput> inputs) {
        var controlled = inputs.stream().filter(i -> i.resolution().controlled()).toList();
        if (controlled.isEmpty()) return uncontrolledResolution();
        if (controlled.size() == 1) return controlled.getFirst().resolution();

        var authorities = controlled.stream().filter(ArbitratedInput::cabAuthority).toList();
        boolean authorityConflict = authorities.size() > 1;
        boolean emergency = false;
        boolean blocked = authorityConflict;
        double brakeD = 0d;
        double maxBrakeI = 0d;
        Set<UUID> activeMonitors = new LinkedHashSet<>();
        for (ArbitratedInput item : controlled) {
            Resolution r = item.resolution();
            emergency |= r.emergency();
            blocked |= r.tractionBlocked();
            brakeD = Math.max(brakeD, r.command().brakeD());
            maxBrakeI = Math.max(maxBrakeI, r.command().brakeI());
            activeMonitors.addAll(r.activeMonitors());
        }
        if (emergency) {
            brakeD = 1d;
            blocked = true;
        }

        TractionMode mode;
        CabCommand.Reverser reverser;
        double brakeI;
        double traction;
        if (authorities.size() == 1) {
            Resolution master = authorities.getFirst().resolution();
            mode = master.mode();
            reverser = master.command().reverser();
            brakeI = master.command().brakeI();
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = blocked ? 0d : master.command().traction();
        } else {
            List<ArbitratedInput> modeSources = authorities.isEmpty() ? controlled : authorities;
            TractionMode firstMode = modeSources.getFirst().resolution().mode();
            boolean uniformMode =
                    modeSources.stream().allMatch(i -> i.resolution().mode() == firstMode);
            mode = uniformMode ? firstMode : TractionMode.NATIVE;
            reverser = CabCommand.Reverser.NEUTRAL;
            brakeI = authorities.isEmpty() ? 0d : maxBrakeI;
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = 0d;
        }
        return new Resolution(
                true,
                mode,
                new CabCommand(reverser, traction, brakeI, brakeD),
                emergency,
                blocked,
                List.copyOf(activeMonitors));
    }

    /** Only the selected, connected cab in this carriage; placement is independent of handles. */
    public Optional<CabPlacement> selectedCab(TrainDeviceLocation location) {
        Context context = context(location);
        var device = context.devices.get(context.selected);
        if (device == null || !device.connected || context.bypassed.contains(device.id))
            return Optional.empty();
        return Optional.ofNullable(context.placements.get(device.id));
    }

    public List<CabPlacement> cabPlacements(TrainDeviceLocation location) {
        Context context = context(location);
        return context.devices.values().stream()
                .filter(d -> d.connected && d.role == Role.CAB)
                .map(d -> context.placements.get(d.id))
                .filter(Objects::nonNull)
                .filter(p -> p.location().carriageId().equals(location.carriageId()))
                .toList();
    }

    private final Map<UUID, Context> contexts = new LinkedHashMap<>();
    private final Map<UUID, CompoundTag> pendingRestore = new LinkedHashMap<>();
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
                }
                context.retireLiveOwnership();
                context.owner = this;
                contexts.put(location.carriageId(), context);
            }
        }
        Context result = contexts.computeIfAbsent(location.carriageId(), id -> new Context());
        CompoundTag restored = pendingRestore.remove(location.carriageId());
        if (restored != null) result.readData(restored, 0);
        refreshRouting(result, location);
        return result;
    }

    private void refreshRouting(Context c, TrainDeviceLocation location) {
        c.relocate(location);
        if (manager != null
                && manager.getTrain() != null
                && c.receiver != null
                && c.receiver.active()) {
            c.receiver.relocate(c.location);
        }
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

    /**
     * Connects a cab to the circuit for its carriage.
     *
     * @param location cab position and current route
     * @param id cab device identifier
     * @param label display label for status queries
     * @return a connection for submitting cab input and releasing the registration
     */
    public CabConnection registerCab(TrainDeviceLocation location, UUID id, String label) {
        Context c = context(location);
        connectBus(c, location);
        return new CabConnection(location, id, c, c.registerCab(id, label));
    }

    /**
     * Connects a protection monitor to the circuit for its carriage.
     *
     * @param location monitor position and current route
     * @param id monitor device identifier
     * @param label display label for status queries
     * @return a connection for publishing constraints and releasing the registration
     */
    public MonitorConnection registerMonitor(TrainDeviceLocation location, UUID id, String label) {
        Context c = context(location);
        connectBus(c, location);
        return new MonitorConnection(location, id, c, c.registerMonitor(id, label));
    }

    private void connectBus(Context c, TrainDeviceLocation location) {
        if (manager == null || manager.getTrain() == null) return;
        refreshRouting(c, location);
        if (c.receiver != null && c.receiver.active()) return;
        c.receiver =
                manager.security()
                        .register(
                                c.location,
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
                : manager.security().registerCircuitPublisher(location, id);
    }

    public CabConnection registerCab(UUID id, String label) {
        Context c = single();
        return new CabConnection(null, id, c, c.registerCab(id, label));
    }

    public MonitorConnection registerMonitor(UUID id, String label) {
        Context c = single();
        return new MonitorConnection(null, id, c, c.registerMonitor(id, label));
    }

    /** A cab attachment. Keep the connection open while the cab is available on its carriage. */
    public final class CabConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.CabConnection delegate;
        private final TrainSecuritySystem.DeviceConnection publisher;
        private CabInput pending;
        private boolean leaseActive;
        private boolean closed;

        private CabConnection(TrainDeviceLocation l, UUID id, Context c, Context.CabConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            publisher = publisher(l, id);
            leaseActive = publisher != null;
            CabConnection previous = c.cabOwners.put(id, this);
            if (previous != null) previous.releaseLeaseOnly();
        }

        private TrainDeviceLocation currentLocation() {
            if (location == null || context.location == null) return location;
            return new TrainDeviceLocation(
                    context.location.trainId(),
                    context.location.carriageIndex(),
                    location.carriageId(),
                    location.position());
        }

        public TrainDeviceLocation location() {
            return currentLocation();
        }

        public UUID deviceId() {
            return id;
        }

        void releaseLeaseOnly() {
            if (leaseActive) {
                leaseActive = false;
                if (publisher != null) publisher.releaseCircuitPublisher(null);
            }
        }

        /**
         * Records the cab's physical facing for the active connection. Call when cab placement is
         * established or changes so acquisition can determine its longitudinal orientation.
         *
         * @param facing cab's facing in the carriage frame
         */
        public void placement(net.minecraft.core.Direction facing) {
            TrainDeviceLocation current = currentLocation();
            if (!closed
                    && context.cabOwners.get(id) == this
                    && epoch == context.epoch
                    && current != null)
                context.placements.put(
                        id, new CabPlacement(id, current, Objects.requireNonNull(facing)));
        }

        /**
         * Publishes a cab request for circuit resolution. Submit through the current connection;
         * calls through expired, closed or replaced connections are ignored.
         *
         * @param input requested reverser, traction and braking settings
         */
        public void submit(CabInput input) {
            if (closed || context.cabOwners.get(id) != this || epoch != context.epoch) return;
            pending = Objects.requireNonNull(input);
            if (publisher == null) delegate.submit(input);
            else if (publisher.active())
                publisher.emit(
                        TrainControlEvents.CAB,
                        input,
                        manager.security().currentTick(currentLocation()));
        }

        public void close() {
            if (!context.cabOwners.remove(id, this)) {
                releaseLeaseOnly();
                closed = true;
                return;
            }
            context.placements.remove(id);
            if (!closed && epoch == context.epoch && (publisher == null || publisher.active())) {
                // Removal must retain an emergency submitted in this phase even though closing
                // the circuit attachment discards its pending control messages.
                if (pending != null) delegate.submit(pending);
                delegate.close();
            }
            if (leaseActive) {
                leaseActive = false;
                if (publisher != null)
                    publisher.releaseCircuitPublisher(TrainControlEvents.CAB);
            }
            closed = true;
        }
    }

    /** A protection monitor attachment that publishes constraints to its carriage circuit. */
    public final class MonitorConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.MonitorConnection delegate;
        private final TrainSecuritySystem.DeviceConnection publisher;
        private MonitorOutput pending;
        private boolean leaseActive;
        private boolean closed;

        private MonitorConnection(
                TrainDeviceLocation l, UUID id, Context c, Context.MonitorConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            publisher = publisher(l, id);
            leaseActive = publisher != null;
            MonitorConnection previous = c.monitorOwners.put(id, this);
            if (previous != null) previous.releaseLeaseOnly();
        }

        private TrainDeviceLocation currentLocation() {
            if (location == null || context.location == null) return location;
            return new TrainDeviceLocation(
                    context.location.trainId(),
                    context.location.carriageIndex(),
                    location.carriageId(),
                    location.position());
        }

        public TrainDeviceLocation location() {
            return currentLocation();
        }

        public UUID deviceId() {
            return id;
        }

        void releaseLeaseOnly() {
            if (leaseActive) {
                leaseActive = false;
                if (publisher != null) publisher.releaseCircuitPublisher(null);
            }
        }

        /**
         * Publishes the monitor's latest constraints for circuit resolution. Calls through expired,
         * closed or replaced connections are ignored.
         *
         * @param output constraints to contribute from this monitor
         */
        public void drive(MonitorOutput output) {
            if (closed || context.monitorOwners.get(id) != this || epoch != context.epoch) return;
            pending = Objects.requireNonNull(output);
            if (publisher == null) delegate.drive(output);
            else if (publisher.active())
                publisher.emit(
                        TrainControlEvents.CONSTRAINT,
                        output,
                        manager.security().currentTick(currentLocation()));
        }

        public void close() {
            if (!context.monitorOwners.remove(id, this)) {
                releaseLeaseOnly();
                closed = true;
                return;
            }
            if (!closed && epoch == context.epoch && (publisher == null || publisher.active())) {
                if (pending != null) delegate.drive(pending);
                delegate.close();
            }
            if (leaseActive) {
                leaseActive = false;
                if (publisher != null)
                    publisher.releaseCircuitPublisher(TrainControlEvents.CONSTRAINT);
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

    public boolean hasCabAuthority(TrainDeviceLocation l) {
        return context(l).hasActiveSelectedCab();
    }

    /**
     * Effective execution resolution for a specific carriage: combines consist-wide traction
     * arbitration and trainline safety/{@code brakeD} constraints with this carriage's own
     * independent {@code brakeI}.
     */
    public Resolution effectiveResolution(TrainDeviceLocation l) {
        Context localContext = context(l);
        Resolution local = localContext.resolution();
        if (contexts.size() <= 1) return execution.controlled() ? execution : local;
        if (!execution.controlled() && !local.controlled()) return execution;
        double localBrakeI = local.command().brakeI();
        double trainBrakeD = Math.max(execution.command().brakeD(), local.command().brakeD());
        boolean emergency = execution.emergency() || local.emergency();
        if (emergency) trainBrakeD = 1d;
        boolean blocked =
                execution.tractionBlocked()
                        || local.tractionBlocked()
                        || emergency
                        || trainBrakeD > 0
                        || localBrakeI > 0;
        CabCommand command =
                new CabCommand(
                        execution.command().reverser(),
                        blocked ? 0d : execution.command().traction(),
                        localBrakeI,
                        trainBrakeD);
        Set<UUID> monitors = new LinkedHashSet<>(execution.activeMonitors());
        monitors.addAll(local.activeMonitors());
        return new Resolution(
                true, execution.mode(), command, emergency, blocked, List.copyOf(monitors));
    }

    public double carriageBrake(UUID carriageId) {
        if (!execution.controlled()) return 0d;
        if (contexts.isEmpty()) return execution.command().brake();
        Context local = contexts.get(carriageId);
        double localBrakeI = local == null ? 0d : local.resolution().command().brakeI();
        return Math.max(localBrakeI, execution.command().brakeD());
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
        return contexts.values().stream().filter(Context::hasActiveSelectedCab).count() > 1;
    }

    public Resolution resolution() {
        return execution;
    }

    /**
     * Shared consist arbitration: suppresses traction when cab authority is ambiguous, while
     * preserving consist-wide {@code emergency}, {@code tractionBlocked}, and {@code brakeD}.
     */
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
        var inputs = new ArrayList<ArbitratedInput>();
        for (var c : List.copyOf(contexts.values())) {
            if (c.receiver != null && c.receiver.active())
                manager.security().dispatch(c.location, manager.security().currentTick(c.location));
            var r = c.resolve();
            if (c.receiver != null && c.receiver.active())
                c.receiver.emit(
                        TrainControlEvents.RESOLUTION,
                        r,
                        manager.security().currentTick(c.location));
            if (r.controlled()) inputs.add(new ArbitratedInput(c.hasActiveSelectedCab(), r));
        }
        execution = combineResolutions(inputs);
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
        context.retireLiveOwnership();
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
        private final Map<UUID, TrainCircuitSystem.CabConnection> cabOwners = new HashMap<>();
        private final Map<UUID, TrainCircuitSystem.MonitorConnection> monitorOwners =
                new HashMap<>();
        private final Map<UUID, CabPlacement> placements = new HashMap<>();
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

        boolean hasActiveSelectedCab() {
            Device cab = devices.get(selected);
            return cab != null
                    && cab.role == Role.CAB
                    && cab.connected
                    && !bypassed.contains(cab.id);
        }

        void relocate(TrainDeviceLocation next) {
            net.minecraft.core.BlockPos pos =
                    location != null && net.minecraft.core.BlockPos.ZERO.equals(next.position())
                            ? location.position()
                            : next.position();
            location =
                    new TrainDeviceLocation(
                            next.trainId(), next.carriageIndex(), next.carriageId(), pos);
            if (!placements.isEmpty()) {
                for (var entry : List.copyOf(placements.entrySet())) {
                    CabPlacement p = entry.getValue();
                    TrainDeviceLocation updated =
                            new TrainDeviceLocation(
                                    next.trainId(),
                                    next.carriageIndex(),
                                    next.carriageId(),
                                    p.location().position());
                    if (!p.location().sameRouting(updated)) {
                        placements.put(
                                entry.getKey(), new CabPlacement(p.id(), updated, p.facing()));
                    }
                }
            }
        }

        void retireLiveOwnership() {
            epoch++;
            if (receiver != null) {
                receiver.close();
                receiver = null;
            }
            for (var cab : List.copyOf(cabOwners.values())) {
                if (cab.pending != null && cab.pending.emergency()) cab.delegate.device.latched = true;
                cab.releaseLeaseOnly();
            }
            cabOwners.clear();
            for (var mon : List.copyOf(monitorOwners.values())) {
                if (mon.pending != null
                        && (mon.pending.emergency()
                                || mon.pending.minimumBrake() > 0
                                || mon.pending.tractionBlocked())) {
                    mon.delegate.drive(mon.pending);
                }
                mon.releaseLeaseOnly();
            }
            monitorOwners.clear();
            placements.clear();
            for (Device d : devices.values()) {
                if (d.role == Role.CAB) {
                    d.latched |= d.input.emergency();
                    d.input = CabInput.idle();
                    d.connected = false;
                }
            }
        }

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
            for (var cab : List.copyOf(cabOwners.values())) cab.releaseLeaseOnly();
            cabOwners.clear();
            for (var mon : List.copyOf(monitorOwners.values())) mon.releaseLeaseOnly();
            monitorOwners.clear();
            placements.clear();
            devices.clear();
            bypassed.clear();
            mode = parseTractionMode(tag);
            engaged = tag.getBoolean("Engaged");
            profileId = parseProfileId(tag);
            profileEmergency = tag.getBoolean("ProfileEmergency");
            profileOutput = MonitorOutput.clear();
            selected = tag.hasUUID("SelectedCab") ? tag.getUUID("SelectedCab") : null;
            for (Tag entry : tag.getList("Devices", Tag.TAG_COMPOUND)) {
                CompoundTag t = (CompoundTag) entry;
                if (!t.hasUUID("Id")) continue;
                UUID id = t.getUUID("Id");
                if (t.getBoolean("Bypassed")) bypassed.add(id);
                if (t.contains("Role", Tag.TAG_STRING)) {
                    Role role = parseRole(t.getString("Role"), id);
                    if (role == null) continue;
                    Device d = new Device(id, t.getString("Label"), role);
                    d.connected = false;
                    d.latched = t.getBoolean("Emergency");
                    double minBrake = t.getDouble("MinimumBrake");
                    if (!Double.isFinite(minBrake)) minBrake = 0d;
                    minBrake = Math.clamp(minBrake, 0d, 1d);
                    d.output =
                            new MonitorOutput(
                                    t.getBoolean("TractionBlocked"),
                                    minBrake,
                                    t.getBoolean("RequestedEmergency"));
                    devices.put(id, d);
                }
            }
            resolve();
        }

        private static TractionMode parseTractionMode(CompoundTag tag) {
            if (!tag.contains("TractionMode", Tag.TAG_STRING)) return TractionMode.LATTICE;
            String raw = tag.getString("TractionMode");
            if ("KASUGA".equalsIgnoreCase(raw)) return TractionMode.LATTICE;
            try {
                return TractionMode.valueOf(raw);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("未知牵引模式 '{}'，已降级为 LATTICE", raw);
                return TractionMode.LATTICE;
            }
        }

        private static ResourceLocation parseProfileId(CompoundTag tag) {
            if (!tag.contains("Profile", Tag.TAG_STRING)) return TrainCircuitProfiles.BASIC;
            String raw = tag.getString("Profile");
            ResourceLocation parsed = ResourceLocation.tryParse(raw);
            if (parsed != null && "kasuga".equals(parsed.getNamespace())) {
                parsed = ResourceLocation.fromNamespaceAndPath("lattice", parsed.getPath());
            }
            if (parsed != null && TrainCircuitProfiles.ids().contains(parsed)) {
                return parsed;
            }
            LOGGER.warn("未知或非法的列车电路配置 '{}'，已降级为 {}", raw, TrainCircuitProfiles.BASIC);
            return TrainCircuitProfiles.BASIC;
        }

        private static Role parseRole(String raw, UUID id) {
            try {
                return Role.valueOf(raw);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("未知列车电路设备角色 '{}'（设备 {}），已跳过该设备状态恢复", raw, id);
                return null;
            }
        }
    }
}
