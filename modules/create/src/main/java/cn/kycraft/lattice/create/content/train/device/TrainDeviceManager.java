package cn.kycraft.lattice.create.content.train.device;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.sync.TrainDeviceSyncManager;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;
import cn.kycraft.lattice.structure.Pair;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import org.slf4j.Logger;

import java.util.*;

import javax.annotation.Nullable;

public class TrainDeviceManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 同一设备同一回调的异常日志间隔：窗口内的重复异常只记 debug，避免每 tick 刷屏。 */
    public static final long FAILURE_LOG_INTERVAL_MILLIS = 60_000L;

    public static final String TAG_SYSTEMS = "TrainDeviceSystems";
    public static final String TAG_SYSTEM_TYPE = "Type";
    public static final String TAG_FORMAT = "TrainDeviceSystemsFormat";
    public static final int CURRENT_FORMAT = 1;

    private final Train train;
    private TrainDrivingControl drivingControl;
    private cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem fallbackCircuit;
    private cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem fallbackSecurity;
    private long preparedControlTick = Long.MIN_VALUE;
    private boolean preparingControl;

    private List<Runnable> pendingAxles;

    public boolean isCollectingAxles() {
        return pendingAxles != null;
    }

    /** A ghost shadow may roll its rail cursors back after a complete Create train tick. */
    public List<Runnable> collectAxlePassages(Runnable motion) {
        var previous = pendingAxles;
        pendingAxles = new ArrayList<>();
        try {
            motion.run();
            return pendingAxles;
        } finally {
            pendingAxles = previous;
        }
    }

    public void notifyAxlePassage(AxlePassageSensor sensor, boolean towardsPrimary) {
        if (pendingAxles == null) sensor.onAxlePassage(this, towardsPrimary);
        else pendingAxles.add(() -> sensor.onAxlePassage(this, towardsPrimary));
    }

    public TrainDrivingControl drivingControl() {
        if (drivingControl == null) drivingControl = new TrainDrivingControl(circuit());
        return drivingControl;
    }

    /**
     * Accesses the train's carriage-local circuit system, creating it on first use. If stored
     * circuit data could not be read, the manager preserves it and returns a detached circuit.
     *
     * @return circuit to use for cab and protection monitor connections
     */
    public cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem circuit() {
        var type = cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE;
        if (this.unreadableTypes.contains(type)) {
            logFailure(
                    type,
                    "circuit",
                    new IllegalStateException(
                            "存档中的 TrainCircuitSystem 条目读档失败，已原样保留并降级为脱离控制副本"));
            if (fallbackCircuit == null)
                fallbackCircuit =
                        new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem(
                                null);
            return fallbackCircuit;
        }
        return getOrCreateSystem(type);
    }

    /**
     * Accesses the train's acquisition and device bus system, creating it on first use. If stored
     * acquisition data could not be read, the manager preserves it and returns an isolated system.
     *
     * @return system to use for carriage-local providers and event endpoints
     */
    public cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem security() {
        var type = cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE;
        if (this.unreadableTypes.contains(type)) {
            logFailure(
                    type,
                    "security",
                    new IllegalStateException(
                            "存档中的 TrainSecuritySystem 条目读档失败，已原样保留并降级为隔离空副本"));
            if (fallbackSecurity == null)
                fallbackSecurity =
                        new cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem(
                                null);
            return fallbackSecurity;
        }
        return getOrCreateSystem(type);
    }

    /**
     * Deterministic control barrier, shared by every backend before any speed/force integration.
     */
    public void prepareControl(Level level, long tick) {
        if (preparedControlTick == tick
                || preparingControl
                || (level != null && level.isClientSide)) return;
        preparingControl = true;
        try {
            var circuitType =
                    cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE;
            var securityType =
                    cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE;
            var circuit = safeInvoke(circuitType, "circuit", this::circuit, null);
            var security = safeInvoke(securityType, "security", this::security, null);
            if (circuit != null && !this.unreadableTypes.contains(circuitType) && train != null)
                safeInvoke(circuitType, "observeSpeed", () -> circuit.observeSpeed(train.speed));
            for (var entry : List.copyOf(systems.entrySet()))
                safeInvoke(
                        entry.getKey(), "updateInputs", () -> entry.getValue().updateInputs(level));
            if (security != null && !this.unreadableTypes.contains(securityType))
                safeInvoke(securityType, "sample", () -> security.sample(tick));
            for (var entry : List.copyOf(systems.entrySet()))
                safeInvoke(
                        entry.getKey(),
                        "updateMonitors",
                        () -> entry.getValue().updateMonitors(level));
            if (circuit != null && !this.unreadableTypes.contains(circuitType))
                safeInvoke(circuitType, "resolve", circuit::resolve);
            preparedControlTick = tick;
        } finally {
            preparingControl = false;
        }
    }

    public TrainDeviceManager(Train train) {
        this.train = train;
        this.systems.putAll(TrainDeviceRegistry.createInitialContextDevices(this));
        resetConsistBaseline();
    }

    private boolean cachedCancelSlowdown = false;

    public static Pair<TrainDeviceManager, TrainDeviceLocation> getManager(
            MovementContext context) {
        if (context.contraption == null
                || !(context.contraption.entity instanceof CarriageContraptionEntity entity))
            return null;
        return Pair.of(
                getManager(entity.getCarriage().train),
                new TrainDeviceLocation(entity.trainId, entity.carriageIndex,
                        ((cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity) entity.getCarriage()).lattice$carriageId(), context.localPos));
    }

    public static Pair<TrainDeviceManager, TrainDeviceLocation> getManager(
            AbstractContraptionEntity contraption, BlockPos position) {
        if (!(contraption instanceof CarriageContraptionEntity)) return null;
        CarriageContraptionEntity entity = ((CarriageContraptionEntity) contraption);
        return Pair.of(
                getManager(entity.getCarriage().train),
                new TrainDeviceLocation(entity.trainId, entity.carriageIndex,
                        ((cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity) entity.getCarriage()).lattice$carriageId(), position));
    }

    public static TrainDeviceManager getManager(Train train) {
        return ((TrainDeviceProvider) train).lattice$getDeviceManager();
    }

    /** 列车级设备容器。用 {@link LinkedHashMap} 保证遍历顺序稳定（等于注册/读档顺序）， 便于复现问题，也让存档写出的条目顺序可预期。 */
    protected final HashMap<TrainDeviceSystemType<?>, TrainDeviceSystem> systems =
            new LinkedHashMap<>();

    /** 认不出类型、类型当前未注册、或读档失败的存档条目：<b>原样保留</b>，下次写档原字节回写。 这类条目不会用默认实例、也不会用新数据覆盖。 */
    private final List<CompoundTag> preservedSystems = new ArrayList<>();

    /** 读档失败（已原样保留）的类型：既不会补建默认实例，也不允许被新实例顶掉。 */
    private final Set<TrainDeviceSystemType<?>> unreadableTypes = new HashSet<>();

    /** 每个活设备最近一次完整序列化的条目，初始值来自读档。 */
    private final Map<TrainDeviceSystemType<?>, CompoundTag> lastSerialized = new LinkedHashMap<>();

    /** 上一次已知的编组（车厢 UUID 序列），用于下一 tick 开头的重映射。 */
    @Nullable private List<UUID> baselineCarriageIds;

    private boolean identitiesUnavailable;

    /** 编组变化信号（世界事件里只置位，动作推到下一 tick）。 */
    private boolean consistDirty = false;

    /** 异常日志限流器：同一设备同一回调的重复异常不会刷屏。 */
    private final DeviceFailureLog failureLog = new DeviceFailureLog(FAILURE_LOG_INTERVAL_MILLIS);

    // ------------------------------------------------------------------
    // 持久化
    // ------------------------------------------------------------------

    /**
     * 读档。构造期创建的上下文设备实例会被复用，存档里缺的条目按 {@code contextDevice} 补建。
     *
     * <p>数据保全（review 口径）：认不出类型 / 未注册 / 读档失败的条目一律<b>原样保留</b>，
     * 不用默认实例顶掉、不写回「能解析的那部分」。读档失败的条目在下次写档时原字节回写， 因此坏条目里的原始数据不会被这次读档吞掉。
     */
    public void read(CompoundTag tag) {
        drivingControl = null;
        fallbackCircuit = null;
        fallbackSecurity = null;
        preparedControlTick = Long.MIN_VALUE;
        Map<TrainDeviceSystemType<?>, TrainDeviceSystem> existing =
                new LinkedHashMap<>(this.systems);
        List<CompoundTag> preserved = new ArrayList<>();
        this.systems.clear();
        this.preservedSystems.clear();
        this.unreadableTypes.clear();
        this.lastSerialized.clear();
        this.failureLog.clear();

        if (!tag.contains(TAG_SYSTEMS)) {
            // 升级前的存档，或列车 NBT 被其它模组重建过：没有设备数据，全部按上下文设备重建。
            for (TrainDeviceSystemType<?> type : TrainDeviceRegistry.CONTEXT) {
                this.systems.put(type, existing.computeIfAbsent(type, key -> key.create(this)));
            }
            LOGGER.info("列车 {} 的存档中没有设备数据，已重建 {} 个上下文设备", describeTrain(), this.systems.size());
            resetConsistBaseline();
            updateCache();
            return;
        }

        ListTag systemList = tag.getList(TAG_SYSTEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < systemList.size(); i++) {
            CompoundTag systemTag = systemList.getCompound(i);
            // 先留一份原始字节：迁移/读取可能就地改 tag，回写兜底用的必须是磁盘上的原样。
            CompoundTag raw = systemTag.copy();
            String typeString = systemTag.getString(TAG_SYSTEM_TYPE);
            ResourceLocation typeId = ResourceLocation.tryParse(typeString);
            if (typeId == null) {
                LOGGER.error("列车 {} 的设备条目缺少合法 Type（{}），原始 NBT 已原样保留", describeTrain(), typeString);
                preserved.add(raw);
                continue;
            }
            TrainDeviceSystemType<?> type = TrainDeviceRegistry.get(typeId);
            if (type == null) {
                LOGGER.warn("列车 {} 引用了未知或未注册的设备类型 {}，原始 NBT 已原样保留", describeTrain(), typeId);
                preserved.add(raw);
                continue;
            }
            TrainDeviceSystem system = existing.get(type);
            if (system == null) {
                system = type.create(this);
            }
            try {
                system.read(systemTag);
            } catch (Exception e) {
                // 不重置为默认实例（那等于把这条原始数据删掉），原样保留并跳过补建。
                LOGGER.error("设备 {} 在列车 {} 上读档失败，该条目已原样保留（不补默认值、不覆盖）", typeId, describeTrain(), e);
                preserved.add(raw);
                this.unreadableTypes.add(type);
                continue;
            }
            this.systems.put(type, system);
            this.lastSerialized.put(type, raw);
        }

        // 存档里缺的上下文设备自动补建（老版本 read() 会把它们清掉）；读档失败的类型不补建。
        for (TrainDeviceSystemType<?> type : TrainDeviceRegistry.CONTEXT) {
            if (this.systems.containsKey(type) || this.unreadableTypes.contains(type)) {
                continue;
            }
            TrainDeviceSystem system = existing.get(type);
            this.systems.put(type, system != null ? system : type.create(this));
            LOGGER.info(
                    "列车 {} 的存档缺少上下文设备 {}，已补建", describeTrain(), TrainDeviceRegistry.getKey(type));
        }

        this.preservedSystems.clear();
        this.preservedSystems.addAll(preserved);
        resetConsistBaseline();
        updateCache();
    }

    /**
     * 写档。<b>绝不静默丢条目</b>：
     *
     * <ul>
     *   <li>读不懂 / 未注册的历史条目原样回写；
     *   <li>设备写失败时沿用最近的完整条目；首次写失败只跳过该设备，本实例下次保存会重试；
     *   <li>绕过注册校验放入的设备同样隔离，并记录错误，以免影响其他设备。
     * </ul>
     */
    public void write(CompoundTag tag) {
        ListTag systemList = new ListTag();
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystemType<?> type = entry.getKey();
            ResourceLocation id = TrainDeviceRegistry.getKey(type);
            if (id == null || TrainDeviceRegistry.get(id) != type) {
                LOGGER.error("列车 {} 的设备 {} 已失去注册绑定，跳过本次序列化", describeTrain(), type);
                CompoundTag previous = lastSerialized.get(type);
                if (previous != null) systemList.add(previous.copy());
                continue;
            }
            CompoundTag systemTag = new CompoundTag();
            systemTag.putString(TAG_SYSTEM_TYPE, id.toString());
            try {
                entry.getValue().write(systemTag);
            } catch (Exception e) {
                CompoundTag previous = lastSerialized.get(type);
                if (previous == null) {
                    LOGGER.error("列车 {} 的新设备 {} 首次序列化失败，本轮跳过，下次保存重试", describeTrain(), id, e);
                } else {
                    LOGGER.error("列车 {} 的设备 {} 序列化失败，沿用上次完整条目", describeTrain(), id, e);
                    systemList.add(previous.copy());
                }
                continue;
            }
            if (this.unreadableTypes.contains(type)) {
                LOGGER.error("设备 {} 在列车 {} 上同时存在读档失败的原条目与新实例，两份都会保留", id, describeTrain());
            }
            lastSerialized.put(type, systemTag.copy());
            systemList.add(systemTag);
        }
        for (CompoundTag preserved : this.preservedSystems) {
            systemList.add(preserved.copy());
        }
        tag.putInt(TAG_FORMAT, CURRENT_FORMAT);
        tag.put(TAG_SYSTEMS, systemList);
    }

    // ------------------------------------------------------------------
    // tick / 信号等回调：全部经 safeInvoke，异常不外抛
    // ------------------------------------------------------------------

    public void tick(Level level) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "tick", () -> system.tick(level));
        }
    }

    public Optional<Double> beforeSpeed() {
        var circuit = getSystem(cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE);
        if (circuit != null && circuit.resolution().controlled()) return Optional.empty();
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            Optional<Double> newSpeed =
                    safeInvoke(
                            entry.getKey(), "beforeSpeed", system::beforeSpeed, Optional.empty());
            if (newSpeed.isPresent()) return newSpeed;
        }
        return Optional.empty();
    }

    public void notifySpeed(double speed) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifySpeed", () -> system.notifySpeed(speed));
        }
    }

    public boolean notifySignalFront(
            Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            // 抛异常时视为「不拦截」，交回 Create 原本的信号 listener。
            if (safeInvoke(
                    entry.getKey(),
                    "notifySignalFront",
                    () -> system.notifySignalFront(distance, pair),
                    false)) {
                return true;
            }
        }
        return false;
    }

    public boolean notifySignalBack(Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            if (safeInvoke(
                    entry.getKey(),
                    "notifySignalBack",
                    () -> system.notifySignalBack(distance, pair),
                    false)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 设备查询 / 创建
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Nullable
    public <T extends TrainDeviceSystem> T getSystem(TrainDeviceSystemType<T> type) {
        if (type == null) {
            return null;
        }
        TrainDeviceSystem system = this.systems.get(type);
        return system == null ? null : (T) system;
    }

    /** 取或创建设备。<b>未注册的类型直接抛异常</b>（fail fast），把故障暴露在调用点的栈上， 而不是等到存档写入时才 NPE。 */
    @SuppressWarnings("unchecked")
    public <T extends TrainDeviceSystem> T getOrCreateSystem(TrainDeviceSystemType<T> type) {
        Objects.requireNonNull(type, "type");
        TrainDeviceSystem existing = this.systems.get(type);
        if (existing != null) {
            return (T) existing;
        }
        ResourceLocation id = TrainDeviceRegistry.getKey(type);
        if (id == null || TrainDeviceRegistry.get(id) != type) {
            throw new IllegalStateException(
                    "设备类型未注册：" + type + "（列车 " + describeTrain() + "），调用点：" + describeCaller());
        }
        if (this.unreadableTypes.contains(type)) {
            // 该类型在存档里有一条读不懂的原始条目还等着回写：绝不能用新实例顶掉它。
            throw new IllegalStateException(
                    "设备类型 "
                            + id
                            + "（列车 "
                            + describeTrain()
                            + "）的存档条目读档失败、已原样保留，拒绝用新实例覆盖；原始数据会原字节回写");
        }
        T system = type.create(this);
        this.systems.put(type, system);
        if (system.isSyncEnabled()) {
            // 玩家可能已经订阅了这列车：新设备要补一次 FULL。
            markSyncDirty(system);
        }
        updateCache();
        return system;
    }

    public boolean cancelSlowdown() {
        return cachedCancelSlowdown;
    }

    public void updateCache() {
        cachedCancelSlowdown = false;
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            cachedCancelSlowdown |=
                    safeInvoke(entry.getKey(), "cancelSlowdown", system::cancelSlowdown, false);
        }
    }

    public void notifyDistance(double distance) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifyDistance", () -> system.notifyDistance(distance));
        }
    }

    public Train getTrain() {
        return train;
    }

    public void notifyDisassemble(Direction assemblyDirection, BlockPos pos) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(
                    entry.getKey(),
                    "notifyDisassemble",
                    () -> system.notifyDisassemble(assemblyDirection, pos));
        }
    }

    public void notifySignalCollection() {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifySignalCollection", system::notifySignalCollection);
        }
    }

    public void earlyTick(Level level) {
        // 编组重映射只在下一次 tick 开头生效，绝不在 setTrain / read 等世界事件里改状态。
        if (level != null && !level.isClientSide) {
            remapConsistIfNeeded();
        }
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "earlyTick", () -> system.earlyTick(level));
        }
    }

    public void onSegmentUpdated(ResourceLocation segmentType) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(
                    entry.getKey(), "onSegmentUpdated", () -> system.onSegmentUpdated(segmentType));
        }
    }

    // ------------------------------------------------------------------
    // 状态同步（I-02）
    // ------------------------------------------------------------------

    /** 设备调用 {@link TrainDeviceSystem#markSyncDirty()} 后落到这里：只置脏，不发包。 */
    public void markSyncDirty(TrainDeviceSystem system) {
        if (system == null || !system.isSyncEnabled()) {
            return;
        }
        TrainDeviceSystemType<?> type = system.getType();
        if (type == null) {
            return;
        }
        TrainDeviceSyncManager.get().markDirty(this, TrainDeviceRegistry.getKey(type));
    }

    /** 是否有任何设备声明了同步；没有时同步通道整个跳过（零开销）。 */
    public boolean hasSyncSystems() {
        for (TrainDeviceSystem system : this.systems.values()) {
            if (system.isSyncEnabled()) {
                return true;
            }
        }
        return false;
    }

    /** 只读视图，供同步管理器按注册 id 序列化。 */
    public Map<TrainDeviceSystemType<?>, TrainDeviceSystem> systemsView() {
        return Collections.unmodifiableMap(this.systems);
    }

    // ------------------------------------------------------------------
    // 编组变化（I-05）
    // ------------------------------------------------------------------

    /** 世界事件（setTrain / addTrain / removeTrain / relocate）里只置位，不动状态。 */
    public void markConsistDirty() {
        this.consistDirty = true;
    }

    /** 上一轮已知的编组，供诊断与单测。 */
    public List<UUID> getBaselineCarriageIds() {
        return baselineCarriageIds == null ? List.of() : baselineCarriageIds;
    }

    /** 编组是否与基线一致；不一致时的重映射动作推到下一 tick 开头。 */
    public boolean isConsistDirty() {
        return consistDirty;
    }

    /**
     * 编组重映射：幂等。序列与基线一致时什么都不做，因此重复读档、多维度 tick 都不会重复触发。
     *
     * <p>身份不完整（缺 {@code LatticeCarriageId}）或身份重复时不猜、不合成 UUID：直接放弃这一轮
     * 重映射，设备状态原样保留（既不清空、也不按错误映射重排），只记一条 error。
     */
    public void remapConsistIfNeeded() {
        if (train == null) {
            return;
        }
        observeConsist(train.id, TrainAssemblies.carriageIds(train));
    }

    void observeConsist(UUID trainId, List<UUID> current) {
        consistDirty = false;
        if (!identitiesUnavailable && current.equals(baselineCarriageIds)) {
            return;
        }
        String problem = describeIdentityProblem(current);
        TrainAssemblyChanged change = null;
        if (problem != null) {
            if (identitiesUnavailable) {
                return;
            }
            identitiesUnavailable = true;
            LOGGER.warn("列车 {} 的编组身份不可用：{}", trainId, problem);
        } else {
            if (baselineCarriageIds != null && !baselineCarriageIds.equals(current)) {
                change = TrainAssemblyChanged.of(trainId, baselineCarriageIds, current);
            }
            identitiesUnavailable = false;
            baselineCarriageIds = List.copyOf(current);
        }
        TrainAssemblyChanged mapping = change;
        for (var entry : systems.entrySet()) {
            safeInvoke(
                    entry.getKey(),
                    "onConsistObserved",
                    () -> entry.getValue().onConsistObserved(problem == null, mapping));
        }
    }

    @Nullable
    private static String describeIdentityProblem(List<UUID> ids) {
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            if (id == null) {
                return "编组第 " + i + " 节车厢没有 LatticeCarriageId";
            }
            if (!seen.add(id)) {
                return "编组第 " + i + " 节车厢的 id 与前面重复（" + id + "）";
            }
        }
        return null;
    }

    private void resetConsistBaseline() {
        List<UUID> ids = TrainAssemblies.carriageIds(train);
        baselineCarriageIds =
                train != null && describeIdentityProblem(ids) == null ? List.copyOf(ids) : null;
        identitiesUnavailable = false;
        this.consistDirty = false;
    }

    // ------------------------------------------------------------------
    // 异常隔离
    // ------------------------------------------------------------------

    private void safeInvoke(TrainDeviceSystemType<?> type, String callback, Runnable body) {
        try {
            body.run();
        } catch (Exception e) {
            logFailure(type, callback, e);
        }
    }

    private <T> T safeInvoke(
            TrainDeviceSystemType<?> type,
            String callback,
            java.util.function.Supplier<T> body,
            T fallback) {
        try {
            return body.get();
        } catch (Exception e) {
            logFailure(type, callback, e);
            return fallback;
        }
    }

    /**
     * 记录设备回调异常：首次带完整栈；同一设备同一回调在 {@link #FAILURE_LOG_INTERVAL_MILLIS} 窗口内只记 debug，窗口外的下一条再记
     * warn。设备本身不计数、不停用。
     */
    private void logFailure(
            @Nullable TrainDeviceSystemType<?> type, String callback, Exception error) {
        String typeId = describeTypeId(type);
        if (!failureLog.shouldLog(typeId + '#' + callback, System.currentTimeMillis())) {
            LOGGER.debug(
                    "设备 {} 的回调 {} 在列车 {} 上再次抛出异常（{} 秒内已记录过）：{}",
                    typeId,
                    callback,
                    describeTrain(),
                    FAILURE_LOG_INTERVAL_MILLIS / 1000,
                    error.toString());
            return;
        }
        LOGGER.warn(
                "设备 {} 的回调 {} 在列车 {} 上抛出异常，已捕获并跳过本次调用：{}",
                typeId,
                callback,
                describeTrain(),
                error.toString(),
                error);
    }

    private static String describeTypeId(@Nullable TrainDeviceSystemType<?> type) {
        if (type == null) {
            return "<unknown>";
        }
        ResourceLocation id = TrainDeviceRegistry.getKey(type);
        return id == null ? type.getClass().getName() : id.toString();
    }

    private String describeTrain() {
        return train == null ? "<detached>" : String.valueOf(train.id);
    }

    private static String describeCaller() {
        return StackWalker.getInstance()
                .walk(
                        frames ->
                                frames.skip(2)
                                        .findFirst()
                                        .map(
                                                frame ->
                                                        frame.getClassName()
                                                                + "#"
                                                                + frame.getMethodName()
                                                                + ":"
                                                                + frame.getLineNumber())
                                        .orElse("<unknown>"));
    }
}
