package cn.kycraft.lattice.create.compat.drive;

import com.simibubi.create.content.trains.entity.*;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;

import cn.kycraft.lattice.create.compat.createconsist.*;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/** Native body -> stable carriage adapter. No position, slope or mode is exposed to LKJ. */
public final class ExternalTrainCarriers {
    private static final String KEY = "LatticeCarriageCarrier";
    private static final Map<MinecraftServer, Map<UUID, Carrier>> SERVERS = new IdentityHashMap<>();

    private ExternalTrainCarriers() {}

    public static final class Carrier {
        private final ServerSubLevel body;
        private Train train;
        private Carriage carriage;
        private boolean standalone;

        private Carrier(ServerSubLevel body, Train train, Carriage carriage, boolean standalone) {
            this.body = body;
            this.train = train;
            this.carriage = carriage;
            this.standalone = standalone;
        }

        public TrainDeviceManager manager() {
            return TrainDeviceManager.getManager(train);
        }

        public Carriage carriage() {
            return carriage;
        }

        public ServerLevel level() {
            return body.getLevel();
        }

        public UUID bodyId() {
            return body.getUniqueId();
        }

        public net.minecraft.world.phys.Vec3 worldPosition(BlockPos storagePos) {
            return body.logicalPose().transformPosition(storagePos.getCenter());
        }

        public BlockPos origin() {
            return body.getPlot().getCenterBlock();
        }

        public TrainDeviceLocation location(BlockPos local) {
            return new TrainDeviceLocation(
                    train.id,
                    train.carriages.indexOf(carriage),
                    ((CarriageIdentity) carriage).lattice$carriageId(),
                    local);
        }

        public List<BlockEntity> blockEntities() {
            return body.getPlot().getLoadedChunks().stream()
                    .flatMap(c -> c.getChunk().getBlockEntities().values().stream())
                    .filter(be -> !be.isRemoved())
                    .toList();
        }

        public double speed() {
            var bogeys =
                    blockEntities().stream()
                            .filter(
                                    b ->
                                            b
                                                    instanceof
                                                    com.crystaelix.simurail.content.bogey
                                                            .PhysicsBogeyBlockEntity)
                            .map(
                                    b ->
                                            (com.crystaelix.simurail.content.bogey
                                                            .PhysicsBogeyBlockEntity)
                                                    b)
                            .sorted(Comparator.comparing(b -> b.getBlockPos().asLong()))
                            .toList();
            if (bogeys.isEmpty()) return Double.NaN;
            // Select a stable body-local longitudinal axis, independent of lever and wheel spin.
            var axis = bogeys.getFirst().getDirection();
            return body.latestLinearVelocity.dot(axis);
        }
    }

    public static List<Carrier> carriers(TrainDeviceManager manager) {
        return SERVERS.values().stream()
                .flatMap(m -> m.values().stream())
                .filter(c -> c.manager() == manager && !c.body.isRemoved())
                .toList();
    }

    public static List<BlockEntity> blocks(
            TrainDeviceManager manager, net.minecraft.world.level.Level level) {
        return carriers(manager).stream()
                .filter(c -> c.level() == level)
                .flatMap(c -> c.blockEntities().stream())
                .toList();
    }

    public static cn.kycraft.lattice.structure.Pair<TrainDeviceManager, TrainDeviceLocation> ownership(
            BlockEntity block) {
        if (block == null || !(block.getLevel() instanceof ServerLevel level)) return null;
        for (var c : SERVERS.getOrDefault(level.getServer(), Map.of()).values())
            if (c.level() == level
                    && !c.body.isRemoved()
                    && c.body.getPlot().contains(block.getBlockPos().getCenter()))
                return cn.kycraft.lattice.structure.Pair.of(
                        c.manager(), c.location(block.getBlockPos().subtract(c.origin())));
        return null;
    }

    public static TrainDeviceManager find(MinecraftServer server, UUID trainId) {
        return SERVERS.getOrDefault(server, Map.of()).values().stream()
                .filter(c -> c.train.id.equals(trainId) && !c.body.isRemoved())
                .map(Carrier::manager)
                .findFirst()
                .orElse(null);
    }

    /** Multiple unconnected native bogey groups do not define one unambiguous train reference. */
    public static boolean referenceGroupUnique(
            TrainDeviceLocation location,
            com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup group) {
        for (var entries : SERVERS.values())
            for (var carrier : entries.values()) {
                if (!carrier.body.isRemoved()
                        && carrier.train.id.equals(location.trainId())
                        && ((CarriageIdentity) carrier.carriage)
                                .lattice$carriageId()
                                .equals(location.carriageId())) {
                    return carrier.blockEntities().stream()
                            .filter(
                                    be ->
                                            be
                                                    instanceof
                                                    com.crystaelix.simurail.content.bogey
                                                            .PhysicsBogeyBlockEntity)
                            .map(
                                    be ->
                                            (com.crystaelix.simurail.content.bogey
                                                            .PhysicsBogeyBlockEntity)
                                                    be)
                            .allMatch(be -> be.getGroup() == group);
                }
            }
        return false;
    }

    public static OptionalDouble speed(TrainDeviceLocation location) {
        for (var server : SERVERS.values())
            for (var carrier : server.values()) {
                if (carrier.body.isRemoved()
                        || !carrier.train.id.equals(location.trainId())
                        || !((CarriageIdentity) carrier.carriage)
                                .lattice$carriageId()
                                .equals(location.carriageId())) continue;
                double value = carrier.speed();
                return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
            }
        return OptionalDouble.empty();
    }

    private static Carrier carrier(TrainDeviceLocation location) {
        return SERVERS.values().stream().flatMap(s -> s.values().stream())
                .filter(c -> !c.body.isRemoved() && c.train.id.equals(location.trainId())
                        && ((CarriageIdentity) c.carriage).lattice$carriageId().equals(location.carriageId()))
                .findFirst().orElse(null);
    }

    private static com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity axisBogey(Carrier carrier) {
        return carrier.blockEntities().stream()
                .filter(b -> b instanceof com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity)
                .map(b -> (com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity) b)
                .min(Comparator.comparing(b -> b.getBlockPos().asLong())).orElse(null);
    }

    public static String axisKey(TrainDeviceLocation location) {
        var carrier = carrier(location);
        var bogey = carrier == null ? null : axisBogey(carrier);
        return bogey == null ? null : location.carriageId() + "/" + bogey.getBlockPos() + "/" + bogey.getFacing();
    }

    public static Optional<net.minecraft.world.phys.Vec3> localLongitudinal(TrainDeviceLocation location) {
        var carrier = carrier(location);
        var bogey = carrier == null ? null : axisBogey(carrier);
        if (bogey == null) return Optional.empty();
        return Optional.of(net.minecraft.world.phys.Vec3.atLowerCornerOf(bogey.getFacing().getNormal()));
    }

    public static Optional<List<UUID>> referenceCarriages(TrainDeviceLocation location) {
        var carrier = carrier(location);
        var bogey = carrier == null ? null : axisBogey(carrier);
        var group = bogey == null ? null : bogey.getGroup();
        if (group == null || !referenceGroupUnique(location, group)) return Optional.empty();
        int sense = referenceSense(location, group);
        if (sense == 0) return Optional.empty();
        var forward = (NativeAxleIdentity) (sense == 1 ? group.getLeadingAxle() : group.getTrailingAxle());
        var reverse = (NativeAxleIdentity) (sense == 1 ? group.getTrailingAxle() : group.getLeadingAxle());
        if (forward == null || reverse == null || forward.lattice$carriageId() == null || reverse.lattice$carriageId() == null)
            return Optional.empty();
        return Optional.of(List.of(forward.lattice$carriageId(), reverse.lattice$carriageId()));
    }

    /** Relates the native group's axle ordering to the same body axis used for measured speed. */
    public static int referenceSense(TrainDeviceLocation location,
            com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup group) {
        var carrier = carrier(location);
        var bogey = carrier == null ? null : axisBogey(carrier);
        return referenceSense(bogey, group);
    }

    static int referenceSense(com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity bogey,
            com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup group) {
        if (bogey == null || bogey.getGroup() != group) return 0;
        int index = group.bogeys.indexOf(bogey);
        if (index < 0) return 0;
        // Group membership already records each bogey's fixed local orientation. Comparing
        // world tangents here would make a correctly installed cab change reference on curves.
        return group.reverseStates.getBoolean(index) ? -1 : 1;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        if (!ModList.get().isLoaded("sable")) return;
        MinecraftServer server = event.getServer();
        var carriers = SERVERS.computeIfAbsent(server, k -> new LinkedHashMap<>());
        Set<UUID> seen = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            var container = SubLevelContainer.getContainer(level);
            if (container == null) continue;
            for (var raw : container.getAllSubLevels()) {
                if (!(raw instanceof ServerSubLevel body) || body.isRemoved()) continue;
                var cart =
                        ModList.get().isLoaded("loconautics")
                                ? com.lycoris.loconautics.trainphysics.state.SableTrainRegistry
                                        .bySubLevel(body.getUniqueId())
                                : null;
                boolean simurail =
                        ModList.get().isLoaded("simurail")
                                && body.getPlot().getLoadedChunks().stream()
                                        .anyMatch(
                                                c ->
                                                        c
                                                                .getChunk()
                                                                .getBlockEntities()
                                                                .values()
                                                                .stream()
                                                                .anyMatch(
                                                                        b ->
                                                                                b
                                                                                        instanceof
                                                                                        com
                                                                                                .crystaelix
                                                                                                .simurail
                                                                                                .content
                                                                                                .bogey
                                                                                                .PhysicsBogeyBlockEntity));
                if (cart == null && !simurail) continue;
                seen.add(body.getUniqueId());
                var carrier = carriers.get(body.getUniqueId());
                if (carrier != null && carrier.body != body) {
                    retire(carrier);
                    carriers.remove(body.getUniqueId());
                    carrier = null;
                }
                Train shadow =
                        cart == null
                                ? null
                                : com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.of(
                                        cart.id());
                Carriage physical = null;
                if (shadow != null) {
                    var members =
                            com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.membersOf(
                                    shadow);
                    for (int i = 0; i < members.size() && i < shadow.carriages.size(); i++)
                        if (members.get(i).cart().equals(cart.id()))
                            physical = shadow.carriages.get(i);
                }
                if (carrier == null) {
                    var userData = body.getUserDataTag();
                    var saved = userData == null ? new CompoundTag() : userData.getCompound(KEY);
                    if (physical == null) {
                        if (!simurail) continue;
                        shadow =
                                NativeTdsCarrier.create(
                                        body.getUniqueId(),
                                        saved.hasUUID("TrainId")
                                                ? saved.getUUID("TrainId")
                                                : UUID.randomUUID());
                        physical = shadow.carriages.getFirst();
                    }
                    if (saved.hasUUID("CarriageId"))
                        ((CarriageIdentity) physical)
                                .lattice$setCarriageId(saved.getUUID("CarriageId"));
                    ((CarriageDeviceState) physical)
                            .lattice$deviceState()
                            .read(saved.getCompound("State"));
                    carrier =
                            new Carrier(
                                    body,
                                    shadow,
                                    physical,
                                    cart == null
                                            || com.lycoris.loconautics.trainphysics.state
                                                            .CreateTrainShadow.of(cart.id())
                                                    == null);
                    carriers.put(body.getUniqueId(), carrier);
                } else if (physical != null
                        && (carrier.carriage != physical || carrier.train != shadow)) {
                    // A rebuilt native mirror inherits the physical body's persistent device state.
                    if (carrier.carriage != physical) {
                        ((CarriageIdentity) physical)
                                .lattice$setCarriageId(
                                        ((CarriageIdentity) carrier.carriage).lattice$carriageId());
                        ((CarriageDeviceState) physical)
                                .lattice$deviceState()
                                .read(
                                        ((CarriageDeviceState) carrier.carriage)
                                                .lattice$deviceState()
                                                .write());
                    }
                    carrier.train = shadow;
                    carrier.carriage = physical;
                    carrier.standalone = false;
                }
                if (ModList.get().isLoaded("simurail"))
                    for (BlockEntity be : carrier.blockEntities())
                        if (be
                                        instanceof
                                        com.crystaelix.simurail.content.bogey
                                                                .PhysicsBogeyBlockEntity
                                                        bogey
                                && bogey.getGroup() != null)
                            SimurailDriveAdapter.bind(
                                    bogey.getGroup(),
                                    carrier.manager(),
                                    carrier.location(BlockPos.ZERO));
                if (carrier.standalone) {
                    double measured = carrier.speed();
                    carrier.train.speed = Double.isFinite(measured) ? measured / 20 : Double.NaN;
                    var manager = carrier.manager();
                    manager.earlyTick(level);
                    manager.tick(level);
                    manager.prepareControl(level, level.getGameTime());
                }
            }
        }
        for (var entry : List.copyOf(carriers.entrySet())) {
            if (!seen.contains(entry.getKey())) {
                retire(entry.getValue());
                carriers.remove(entry.getKey());
            }
        }
    }

    private static void retire(Carrier carrier) {
        if (ModList.get().isLoaded("simurail"))
            SimurailDriveAdapter.unbind(((CarriageIdentity) carrier.carriage).lattice$carriageId());
        // A standalone manager belongs only to this native body. A shadow manager may own
        // other physical carriages; its normal consist scan handles their device lifecycles.
        if (carrier.standalone)
            carrier.manager().notifyDisassemble(net.minecraft.core.Direction.NORTH, BlockPos.ZERO);
        carrier.manager().security().disconnect(carrier.location(BlockPos.ZERO));
    }

    /** Called by Sable's user-data serialization getter, including unload and shutdown saves. */
    public static void writeState(ServerSubLevel body, CompoundTag userData) {
        var carrier =
                SERVERS.getOrDefault(body.getLevel().getServer(), Map.of()).get(body.getUniqueId());
        if (carrier == null || carrier.body != body) return;
        CompoundTag saved = new CompoundTag();
        saved.putUUID("CarriageId", ((CarriageIdentity) carrier.carriage).lattice$carriageId());
        saved.putUUID("TrainId", carrier.train.id);
        saved.put("State", ((CarriageDeviceState) carrier.carriage).lattice$deviceState().write());
        userData.put(KEY, saved);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        var carriers = SERVERS.remove(event.getServer());
        if (carriers != null) carriers.values().forEach(ExternalTrainCarriers::retire);
    }
}
