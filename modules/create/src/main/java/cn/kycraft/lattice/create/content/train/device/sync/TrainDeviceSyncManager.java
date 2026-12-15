package cn.kycraft.lattice.create.content.train.device.sync;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * 服务端设备状态同步：订阅扫描 + 脏标记 flush。
 *
 * <p>数据流：设备改完状态调 {@link TrainDeviceSystem#markSyncDirty()} → 这里记下「该列车的该设备脏了」→
 * 每个 level tick 只处理有订阅者的列车，按 (玩家, 设备) 与「上次已发快照」做字段级 diff，
 * 有变化才发包。没有任何设备声明同步、或没有玩家在附近时，整条路径不产生任何工作。</p>
 */
public final class TrainDeviceSyncManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 订阅扫描间隔（tick）。20 tick = 1 秒。 */
    public static final int SUBSCRIPTION_SCAN_INTERVAL = 20;

    /** 订阅距离：车厢所在位置 8 区块内。 */
    public static final int TRACKING_RANGE_CHUNKS = 8;

    private static final double TRACKING_RANGE = TRACKING_RANGE_CHUNKS * 16.0;

    private static final TrainDeviceSyncManager INSTANCE = new TrainDeviceSyncManager();

    public static TrainDeviceSyncManager get() {
        return INSTANCE;
    }

    private record SentSnapshot(int sequence, CompoundTag tag) {}

    static final class Subscription {
        private final Map<ResourceLocation, SentSnapshot> sent = new HashMap<>();
        private final Set<ResourceLocation> fullRequests = new HashSet<>();

        void requestFull(ResourceLocation typeId) {
            if (sent.containsKey(typeId)) fullRequests.add(typeId);
        }

        void collectRequests(Set<ResourceLocation> dirty) {
            sent.keySet().removeAll(fullRequests);
            dirty.addAll(fullRequests);
            fullRequests.clear();
        }

        void send(UUID trainId, ResourceLocation typeId, CompoundTag snapshot, IntSupplier nextSequence,
                  Consumer<TrainDeviceSyncPayload> transport) {
            SentSnapshot previous = sent.get(typeId);
            TrainDeviceSyncPayload payload;
            if (previous == null) {
                payload = TrainDeviceSyncPayload.full(trainId, nextSequence.getAsInt(), typeId, snapshot);
            } else {
                TrainDeviceSyncDiff diff = TrainDeviceSyncDiff.between(snapshot, previous.tag());
                if (diff.isEmpty()) return;
                payload = TrainDeviceSyncPayload.delta(trainId, nextSequence.getAsInt(), previous.sequence(),
                        typeId, diff.changed(), diff.removedKeys());
            }
            transport.accept(payload);
            sent.put(typeId, new SentSnapshot(payload.sequence(), snapshot));
        }
    }

    static final class TrainSyncState {
        final Map<ServerPlayer, Subscription> subscribers = new HashMap<>();
        final Set<ResourceLocation> dirty = new HashSet<>();
        private final Set<ResourceLocation> retry = new HashSet<>();
        int sequence;

        void markDirty(ResourceLocation typeId) {
            if (!retry.contains(typeId)) dirty.add(typeId);
        }

        void retryFailed() {
            dirty.addAll(retry);
            retry.clear();
        }

        @Nullable
        CompoundTag snapshot(ResourceLocation typeId, TrainDeviceSystem system) {
            try {
                CompoundTag data = new CompoundTag();
                data.putInt("SchemaVersion", system.schemaVersion());
                system.writeSyncTag(data);
                return data.copy();
            } catch (Exception e) {
                retry.add(typeId);
                dirty.remove(typeId);
                LOGGER.warn("设备 {} 生成同步快照失败，下一轮订阅扫描时重试", typeId, e);
                return null;
            }
        }
    }

    private final Map<UUID, TrainSyncState> states = new HashMap<>();

    private TrainDeviceSyncManager() {
    }

    public void markDirty(TrainDeviceManager manager, ResourceLocation typeId) {
        Train train = manager == null ? null : manager.getTrain();
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || train == null || typeId == null) return;
        TrainSyncState state = states.get(train.id);
        if (state != null && Create.RAILWAYS.trains.get(train.id) == train) {
            state.markDirty(typeId);
        }
    }

    public void tick(Level level) {
        if (!(level instanceof ServerLevel serverLevel) || level.dimension() != Level.OVERWORLD) return;
        if (serverLevel.getServer().getTickCount() % SUBSCRIPTION_SCAN_INTERVAL == 0) {
            refreshSubscriptions(serverLevel);
        }
        flushDirty();
    }

    /** 列车拆解 / 注销：通知客户端清镜像并丢掉服务端状态。 */
    public void clearTrain(@Nullable Train train) {
        if (train != null) {
            clearTrain(train.id);
        }
    }

    /** 只有 id 时（例如 GlobalRailwayManager.removeTrain）的入口。 */
    public void clearTrain(@Nullable UUID trainId) {
        if (trainId == null) {
            return;
        }
        TrainSyncState state = states.remove(trainId);
        if (state == null) {
            return;
        }
        TrainDeviceSyncPayload payload = TrainDeviceSyncPayload.clear(trainId, ++state.sequence);
        for (ServerPlayer player : state.subscribers.keySet()) {
            if (!player.hasDisconnected()) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** 服务端卸载时的兜底清理。 */
    public void clearAll() {
        states.clear();
    }

    // ------------------------------------------------------------------
    // 订阅
    // ------------------------------------------------------------------

    private void refreshSubscriptions(ServerLevel level) {
        List<ServerPlayer> players = level.getServer().getPlayerList().getPlayers();
        for (Train train : Create.RAILWAYS.trains.values()) {
            TrainDeviceManager manager = TrainDeviceManager.getManager(train);
            if (manager == null || !manager.hasSyncSystems()) {
                clearTrain(train.id);
                continue;
            }
            TrainSyncState state = states.computeIfAbsent(train.id, id -> new TrainSyncState());
            state.subscribers.keySet().removeIf(player -> {
                if (!players.contains(player) || player.hasDisconnected()) return true;
                if (isTracking(player, train)) return false;
                PacketDistributor.sendToPlayer(player, TrainDeviceSyncPayload.clear(train.id, ++state.sequence));
                return true;
            });
            for (ServerPlayer player : players) {
                Subscription sub = state.subscribers.get(player);
                if (sub == null) {
                    if (!isTracking(player, train)) continue;
                    sub = new Subscription();
                    state.subscribers.put(player, sub);
                    for (var entry : manager.systemsView().entrySet()) {
                        if (entry.getValue().isSyncEnabled()) state.dirty.add(TrainDeviceRegistry.getKey(entry.getKey()));
                    }
                }
                // Coalesce recovery requests per player/device and process at most once per scan.
                sub.collectRequests(state.dirty);
            }
            if (state.subscribers.isEmpty()) {
                states.remove(train.id);
            } else {
                state.retryFailed();
            }
        }
    }

    private static boolean isTracking(ServerPlayer player, Train train) {
        if (player.getVehicle() instanceof CarriageContraptionEntity carriage && train.id.equals(carriage.trainId)) {
            return true;
        }
        for (var carriage : train.carriages) {
            var position = carriage.getPositionInDimension(player.level().dimension());
            if (position.isPresent() && player.position().distanceToSqr(Vec3.atCenterOf(position.get()))
                    <= TRACKING_RANGE * TRACKING_RANGE) return true;
        }
        return false;
    }

    void requestFull(ServerPlayer player, TrainDeviceResyncRequest request) {
        TrainSyncState state = states.get(request.trainId());
        if (state == null) return;
        Subscription sub = state.subscribers.get(player);
        // Only accept devices actually sent to this player. Range is checked again before responding.
        if (sub != null) sub.requestFull(request.systemId());
    }

    private void flushDirty() {
        for (var entry : states.entrySet()) {
            TrainSyncState state = entry.getValue();
            if (state.dirty.isEmpty()) continue;
            Train train = Create.RAILWAYS.trains.get(entry.getKey());
            if (train == null) continue;
            TrainDeviceManager manager = TrainDeviceManager.getManager(train);
            // Drain before callbacks: a device may mark itself dirty while producing a snapshot.
            var pending = new HashSet<>(state.dirty);
            state.dirty.clear();
            for (ResourceLocation typeId : pending) {
                TrainDeviceSystem system = manager.getSystem(TrainDeviceRegistry.get(typeId));
                if (system == null || !system.isSyncEnabled()) continue;
                CompoundTag snapshot = state.snapshot(typeId, system);
                if (snapshot == null) continue;
                for (var subscriber : state.subscribers.entrySet()) {
                    ServerPlayer player = subscriber.getKey();
                    if (!player.hasDisconnected()) {
                        subscriber.getValue().send(train.id, typeId, snapshot, () -> ++state.sequence,
                                payload -> PacketDistributor.sendToPlayer(player, payload));
                    }
                }
            }
        }
    }

    /** 供诊断/单测：当前被跟踪的列车数。 */
    public int trackedTrainCount() {
        return states.size();
    }
}
