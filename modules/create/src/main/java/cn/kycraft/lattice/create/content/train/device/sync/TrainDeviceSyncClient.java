package cn.kycraft.lattice.create.content.train.device.sync;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 客户端每列车一份的设备状态镜像。
 *
 * <p>只保存原始同步 tag，不持有 Train 实例；查询走 {@link TrainDeviceState}。
 * 订阅结束时由 CLEAR 清理。设备增量只能应用在发送方指定的完整基线上。</p>
 */
public final class TrainDeviceSyncClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, TrainMirror> MIRROR = new HashMap<>();

    private TrainDeviceSyncClient() {
    }

    private static final class TrainMirror {
        final Map<ResourceLocation, CompoundTag> systems = new HashMap<>();
        int sequence = Integer.MIN_VALUE;
        final Map<ResourceLocation, Integer> revisions = new HashMap<>();
        final Set<ResourceLocation> awaitingFull = new HashSet<>();
    }

    public static void apply(TrainDeviceSyncPayload payload) {
        apply(payload, id -> null);
    }

    static void apply(TrainDeviceSyncPayload payload, Function<UUID, Train> trainResolver) {
        apply(payload, trainResolver, request -> PacketDistributor.sendToServer(request));
    }

    static void apply(TrainDeviceSyncPayload payload, Function<UUID, Train> trainResolver,
                      Consumer<TrainDeviceResyncRequest> requestFull) {
        UUID trainId = payload.trainId();
        TrainMirror mirror = MIRROR.get(trainId);
        if (mirror != null && payload.sequence() <= mirror.sequence) return;
        if (payload.op() == TrainDeviceSyncPayload.Op.CLEAR) {
            MIRROR.remove(trainId);
            return;
        }
        ResourceLocation systemId = payload.systemId();
        if (systemId == null) return;
        if (mirror == null) {
            mirror = new TrainMirror();
            MIRROR.put(trainId, mirror);
        }
        mirror.sequence = payload.sequence();
        CompoundTag tag;
        if (payload.op() == TrainDeviceSyncPayload.Op.FULL) {
            tag = payload.changed().copy();
            mirror.awaitingFull.remove(systemId);
        } else {
            Integer revision = mirror.revisions.get(systemId);
            if (revision == null || revision != payload.baseSequence()) {
                invalidate(trainId, systemId, requestFull);
                return;
            }
            tag = TrainDeviceSyncDiff.apply(mirror.systems.get(systemId),
                    new TrainDeviceSyncDiff(payload.changed(), payload.removedKeys()));
        }
        mirror.systems.put(systemId, tag);
        mirror.revisions.put(systemId, payload.sequence());
        pushToLocalDevice(trainResolver.apply(trainId), systemId, tag.copy());
    }

    /** Discard an invalid baseline and immediately request a replacement, even on an idle train. */
    public static void invalidate(UUID trainId, ResourceLocation systemId) {
        invalidate(trainId, systemId, request -> PacketDistributor.sendToServer(request));
    }

    static void invalidate(UUID trainId, ResourceLocation systemId, Consumer<TrainDeviceResyncRequest> requestFull) {
        TrainMirror mirror = MIRROR.get(trainId);
        if (mirror == null || !mirror.awaitingFull.add(systemId)) return;
        mirror.systems.remove(systemId);
        mirror.revisions.remove(systemId);
        requestFull.accept(new TrainDeviceResyncRequest(trainId, systemId));
    }

    @Nullable
    public static CompoundTag getOrNull(UUID trainId, ResourceLocation systemId) {
        TrainMirror mirror = MIRROR.get(trainId);
        CompoundTag tag = mirror == null ? null : mirror.systems.get(systemId);
        return tag == null ? null : tag.copy();
    }

    public static boolean isTracking(UUID trainId) {
        return MIRROR.containsKey(trainId);
    }

    static void invalidateAll(Consumer<TrainDeviceResyncRequest> requestFull) {
        for (var entry : MIRROR.entrySet()) {
            for (ResourceLocation device : List.copyOf(entry.getValue().systems.keySet())) {
                invalidate(entry.getKey(), device, requestFull);
            }
        }
    }

    /** The connection has closed, so its subscriptions and pending requests no longer exist. */
    public static void clearAll() {
        MIRROR.clear();
    }

    private static void pushToLocalDevice(@Nullable Train train, ResourceLocation systemId, CompoundTag tag) {
        if (train == null) {
            return;
        }
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        if (manager == null) {
            return;
        }
        TrainDeviceSystemType<?> type = TrainDeviceRegistry.get(systemId);
        if (type == null) {
            return;
        }
        TrainDeviceSystem system = manager.getSystem(type);
        if (system == null) {
            return;
        }
        try {
            int version = tag.getInt("SchemaVersion");
            system.readSyncTag(tag, version);
        } catch (Exception e) {
            LOGGER.debug("设备 {} 在客户端解析同步状态失败", systemId, e);
        }
    }
}
