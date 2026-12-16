package cn.kycraft.lattice.create.scripting;

import com.simibubi.create.Create;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlockItem;
import com.simibubi.create.content.trains.track.TrackPropagator;
import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.client.model.CreateSceneHosts;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import cn.kycraft.lattice.create.mixins.StationAssemblyAccessor;
import cn.kycraft.lattice.scripting.game.ScriptCreateProvider;
import cn.kycraft.lattice.scene.SceneHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;

@Context
@CreateModBeans
public final class CreateScriptProvider implements ScriptCreateProvider {
    @Override public @Nullable Map<String, Object> track(ServerLevel level, BlockPos pos, @Nullable Vec3 direction) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ITrackBlock track)) return null;
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        value.put("material", track.getMaterial().id.toString());
        List<List<Double>> axes = track.getTrackAxes(level, pos, state).stream().map(CreateScriptProvider::vector).toList();
        value.put("axes", axes);
        value.put("normal", vector(track.getUpNormal(level, pos, state)));
        List<BlockPos> connections = level.getBlockEntity(pos) instanceof TrackBlockEntity block
                ? block.getConnections().keySet().stream().sorted().toList() : List.of();
        value.put("connections", connections.stream().map(CreateScriptProvider::position).toList());
        if (direction != null && !axes.isEmpty()) {
            var nearest = track.getNearestTrackAxis(level, pos, state, direction);
            value.put("axis", vector(nearest.getFirst()));
            value.put("direction", nearest.getSecond().name().toLowerCase(Locale.ROOT));
        }
        return value;
    }

    @Override public boolean connectTrack(ServerLevel level, BlockPos from, BlockPos to, ServerPlayer player, boolean extend) {
        if (from.equals(to) || player.isShiftKeyDown() || !player.getAbilities().mayBuild
                || !level.mayInteract(player, from) || !level.mayInteract(player, to)) return false;
        BlockState start = level.getBlockState(from);
        BlockState end = level.getBlockState(to);
        if (!(start.getBlock() instanceof ITrackBlock track) || !(end.getBlock() instanceof ITrackBlock target)
                || !start.hasProperty(TrackBlock.HAS_BE) || !start.hasProperty(TrackBlock.SHAPE)
                || !end.hasProperty(TrackBlock.HAS_BE) || !end.hasProperty(TrackBlock.SHAPE)
                || track.getTrackAxes(level, from, start).size() != 1 || target.getTrackAxes(level, to, end).isEmpty()) return false;
        if (level.getBlockEntity(from) instanceof TrackBlockEntity block && block.isTilted()) return false;
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof TrackBlockItem item)) return false;
        ItemStack selection = held.copy();
        if (!TrackBlockItem.select(level, from, player.getLookAngle(), selection)) return false;
        selection.set(AllDataComponents.TRACK_EXTENDED_CURVE, extend);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(to), Direction.UP, to, false);
        return item.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, selection, hit) {}).consumesAction();
    }

    @Override public boolean disconnectTrack(ServerLevel level, BlockPos from, BlockPos to, boolean drop) {
        if (!(level.getBlockEntity(from) instanceof TrackBlockEntity source)) return false;
        BezierConnection connection = source.getConnections().get(to);
        if (connection == null) return false;
        source.removeConnection(to);
        if (level.getBlockEntity(to) instanceof TrackBlockEntity target) target.removeConnection(from);
        TrackPropagator.onRailRemoved(level, from, level.getBlockState(from));
        level.scheduleTick(from, level.getBlockState(from).getBlock(), 1);
        level.scheduleTick(to, level.getBlockState(to).getBlock(), 1);
        if (drop) connection.spawnItems(level);
        connection.spawnDestroyParticles(level);
        return true;
    }

    @Override public @Nullable Map<String, Object> station(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof StationBlockEntity block)) return null;
        BlockPos target = block.edgePoint.getGlobalPosition();
        GlobalStation station = level.hasChunkAt(target) ? block.getStation() : null;
        Train train = station == null ? null : station.getPresentTrain();
        StationAssemblyAccessor assembly = (StationAssemblyAccessor) block;
        AssemblyException error = assembly.lattice$assemblyError();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", station == null ? null : station.id.toString());
        snapshot.put("name", station == null || station.name == null ? "" : station.name);
        snapshot.put("assembling", block.isAssembling());
        snapshot.put("track", position(target));
        snapshot.put("train", train == null ? null : train.id.toString());
        snapshot.put("assemblyError", error == null ? null : error.component.getString());
        snapshot.put("failedCarriage", error == null || assembly.lattice$failedCarriage() < 0 ? null : assembly.lattice$failedCarriage());
        return snapshot;
    }

    @Override public boolean renameStation(ServerLevel level, BlockPos pos, String name) {
        StationBlockEntity block = activeStation(level, pos);
        return block != null && block.updateName(name);
    }

    @Override public boolean stationAssemblyMode(ServerLevel level, BlockPos pos, boolean enabled, @Nullable ServerPlayer player) {
        StationBlockEntity block = activeStation(level, pos);
        if (block == null || block.isAssembling() == enabled) return false;
        if (enabled) return block.enterAssemblyMode(player);
        block.exitAssemblyMode();
        return !block.isAssembling();
    }

    @Override public @Nullable UUID assembleTrain(ServerLevel level, BlockPos pos, ServerPlayer player) {
        StationBlockEntity block = activeStation(level, pos);
        if (block == null || !block.isAssembling()) return null;
        GlobalStation station = block.getStation();
        if (station.getPresentTrain() != null) return null;
        block.assemble(player.getUUID());
        Train train = station.getPresentTrain();
        if (train == null) return null;
        block.exitAssemblyMode();
        return train.id;
    }

    @Override public boolean disassembleTrain(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        StationBlockEntity block = activeStation(level, pos);
        if (block == null || !block.tryDisassembleTrain(player)) return false;
        if (block.isAssembling()) block.refreshAssemblyInfo();
        else block.enterAssemblyMode(player);
        return true;
    }

    private static @Nullable StationBlockEntity activeStation(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof StationBlockEntity block)) return null;
        if (!level.hasChunkAt(block.edgePoint.getGlobalPosition()) || !block.edgePoint.hasValidTrack()) return null;
        return block.getStation() == null ? null : block;
    }

    @Override public SceneHost contraptionHost(Entity entity) {
        if (!(entity instanceof AbstractContraptionEntity contraption)) throw new IllegalArgumentException("Entity is not a Create contraption");
        return CreateSceneHosts.contraption(contraption);
    }

    private static List<Double> vector(Vec3 vector) { return List.of(vector.x, vector.y, vector.z); }
    private static List<Integer> position(BlockPos position) { return List.of(position.getX(), position.getY(), position.getZ()); }

    @Override public Map<String, Object> train(MinecraftServer server, UUID id) {
        Train train = Create.RAILWAYS.trains.get(id);
        return train == null ? null : snapshot(train);
    }

    @Override public Map<String, Object> trains(MinecraftServer server, int limit) {
        return Map.of("trains", Create.RAILWAYS.trains.values().stream()
                .sorted(Comparator.comparing(train -> train.id.toString()))
                .limit(limit).map(CreateScriptProvider::snapshot).toList());
    }

    @Override public boolean targetSpeed(MinecraftServer server, UUID id, double speed) {
        Train train = Create.RAILWAYS.trains.get(id);
        if (train == null) return false;
        if (speed > train.maxSpeed()) throw new IllegalArgumentException("Target speed exceeds the train's maximum");
        train.approachTargetSpeed((float) speed);
        return true;
    }

    @Override public boolean cancelNavigation(MinecraftServer server, UUID id) {
        Train train = Create.RAILWAYS.trains.get(id);
        if (train == null || train.navigation == null || !train.navigation.isActive()) return false;
        train.navigation.cancelNavigation();
        return true;
    }

    @Override public List<Map<String, Object>> stations(MinecraftServer server, UUID id, int limit) {
        TrackGraph graph = Create.RAILWAYS.trackNetworks.get(id);
        if (graph == null) return List.of();
        return graph.getPoints(EdgePointType.STATION).stream()
                .sorted(Comparator.comparing(station -> station.id)).limit(limit)
                .map(station -> Map.<String, Object>of("id", station.id.toString(),
                        "name", station.name == null ? "" : station.name, "assembling", station.assembling))
                .toList();
    }

    @Override public @Nullable Double navigate(MinecraftServer server, UUID id, UUID destination, double maxCost) {
        Train train = Create.RAILWAYS.trains.get(id);
        if (train == null || train.graph == null || train.derailed) return null;
        GlobalStation station = train.graph.getPoint(EdgePointType.STATION, destination);
        if (station == null || station.assembling) return null;
        DiscoveredPath path = train.navigation.findPathTo(station, maxCost);
        if (path == null) return null;
        double distance = train.navigation.startNavigation(path);
        if (distance < 0 || !Double.isFinite(distance)) return null;
        Create.RAILWAYS.markTracksDirty();
        return distance;
    }

    @Override public void registerTrainDevice(ResourceLocation id, String initialData, int interval,
                                              BiConsumer<MinecraftServer, Map<String, Object>> events) {
        TrainDeviceSystemType<ScriptTrainDeviceSystem> type = TrainDeviceSystemType.of(id,
                manager -> new ScriptTrainDeviceSystem(manager, id, initialData, interval, events));
        TrainDeviceRegistry.register(id, type, true);
    }

    @Override public @Nullable String getTrainDevice(MinecraftServer server, UUID train, ResourceLocation type) {
        ScriptTrainDeviceSystem device = scriptDevice(train, type);
        return device == null ? null : device.data();
    }

    @Override public boolean setTrainDevice(MinecraftServer server, UUID train, ResourceLocation type, String data) {
        ScriptTrainDeviceSystem device = scriptDevice(train, type);
        if (device == null || device.data().equals(data)) return false;
        device.data(data);
        Create.RAILWAYS.markTracksDirty();
        return true;
    }

    private static @Nullable ScriptTrainDeviceSystem scriptDevice(UUID id, ResourceLocation key) {
        Train train = Create.RAILWAYS.trains.get(id);
        TrainDeviceSystemType<?> type = TrainDeviceRegistry.get(key);
        if (train == null || type == null) return null;
        return TrainDeviceManager.getManager(train).getSystem(type) instanceof ScriptTrainDeviceSystem device ? device : null;
    }

    @Override public Map<String, Object> trackNetworks(MinecraftServer server, int limit) {
        List<Map<String, Object>> networks = new ArrayList<>();
        Create.RAILWAYS.trackNetworks.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                .limit(limit).forEach(entry -> {
                    TrackGraph graph = entry.getValue();
                    List<String> dimensions = graph.getNodes().stream().map(TrackNodeLocation::getDimension)
                            .map(ResourceKey::location).map(Object::toString).distinct().sorted().toList();
                    Map<String, Object> snapshot = new LinkedHashMap<>();
                    snapshot.put("id", entry.getKey().toString());
                    snapshot.put("nodes", graph.getNodes().size());
                    snapshot.put("dimensions", dimensions);
                    networks.add(snapshot);
                });
        return Map.of("networks", networks);
    }

    private static Map<String, Object> snapshot(Train train) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", train.id.toString());
        value.put("name", train.name == null ? "" : train.name.getString());
        value.put("speed", train.speed);
        value.put("targetSpeed", train.targetSpeed);
        value.put("throttle", train.throttle);
        value.put("derailed", train.derailed);
        value.put("carriages", train.carriages.size());
        value.put("dimensions", train.getPresentDimensions().stream()
                .map(ResourceKey::location).map(Object::toString).distinct().sorted().toList());
        value.put("navigation", train.navigation != null && train.navigation.isActive());
        value.put("destination", train.navigation == null || train.navigation.destination == null
                ? null : train.navigation.destination.id.toString());
        return value;
    }
}
