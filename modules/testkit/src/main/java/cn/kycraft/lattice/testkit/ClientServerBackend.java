package cn.kycraft.lattice.testkit;

import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;
import cn.kycraft.lattice.testkit.BlockDataSnapshot;
import cn.kycraft.lattice.testkit.BlockPos;
import cn.kycraft.lattice.testkit.EntityQuery;
import cn.kycraft.lattice.testkit.EntityRef;
import cn.kycraft.lattice.testkit.EvidenceRef;
import cn.kycraft.lattice.testkit.ExecutionEnvironment;
import cn.kycraft.lattice.testkit.FixtureSwitchNotSupported;
import cn.kycraft.lattice.testkit.ItemId;
import cn.kycraft.lattice.testkit.LogicalBinding;
import cn.kycraft.lattice.testkit.LogicalKey;
import cn.kycraft.lattice.testkit.MouseButton;
import cn.kycraft.lattice.testkit.PlayerRotation;
import cn.kycraft.lattice.testkit.PlayerSnapshot;
import cn.kycraft.lattice.testkit.SaveRef;
import cn.kycraft.lattice.testkit.ServerReadQuery;
import cn.kycraft.lattice.testkit.ServerReadView;
import cn.kycraft.lattice.testkit.TargetThreadUnavailable;
import cn.kycraft.lattice.testkit.TestFailure;
import cn.kycraft.lattice.testkit.TestReadAdapter;
import cn.kycraft.lattice.testkit.TestReadAdapterRegistry;
import cn.kycraft.lattice.testkit.TestValue;
import cn.kycraft.lattice.testkit.TickAction;
import cn.kycraft.lattice.testkit.Vec3;
import cn.kycraft.lattice.testkit.report.ReportModels;
import cn.kycraft.lattice.testkit.internal.ExecutionSink;
import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.internal.IrisSettingsBridge;
import cn.kycraft.lattice.testkit.internal.ExceptionRelay;
import cn.kycraft.lattice.testkit.internal.TestLaunchConfig;
import cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;

/** The single client plus integrated-server implementation shared by both client environment ids. */
final class ClientServerBackend implements GameOperations, ThreadBridgeRuntime.Dispatcher {
    private static final Object BLOCK_ADAPTER_LOCK = new Object();
    private static final Set<String> BLOCK_ENTITY_FIELDS = Set.of(
            "Items", "Lock", "LootTable", "LootTableSeed", "CustomName",
            "Text1", "Text2", "Text3", "Text4", "Patterns",
            "Primary", "Secondary", "RecordItem", "Book", "Pages",
            "front_text", "back_text");
    private static boolean blockAdapterRegistered;
    private final Minecraft minecraft;
    private final IntegratedServer server;
    private final ServerPlayer serverPlayer;
    private final TestLaunchConfig config;
    private final ExecutionSink sink;
    private final TickQueue clientQueue = new TickQueue();
    private final TickQueue serverQueue = new TickQueue();
    private final ClientInputReleaseSignal closeReleaseSignal = new ClientInputReleaseSignal();
    private final AtomicLong clientTicks = new AtomicLong();
    private final AtomicLong serverTicks = new AtomicLong();
    private volatile long clientHeartbeat = System.nanoTime();
    private volatile long serverHeartbeat = System.nanoTime();
    private volatile boolean closing;
    private volatile boolean terminated;
    private volatile boolean releaseRequested;
    private volatile boolean shutdownReleaseRequested;
    private volatile DesiredInput desiredInput = new DesiredInput();
    private final Set<String> heldKeyNames = ConcurrentHashMap.newKeySet();
    private final Set<MouseButton> heldMouseButtons = ConcurrentHashMap.newKeySet();
    private volatile byte[] screenshotBytes;
    private volatile String screenshotPath;

    ClientServerBackend(Minecraft minecraft, IntegratedServer server, ServerPlayer serverPlayer, TestLaunchConfig config, ExecutionSink sink) {
        this.minecraft = minecraft; this.server = server; this.serverPlayer = serverPlayer; this.config = config; this.sink = sink;
        this.minecraft.options.pauseOnLostFocus = false;
        registerBlockAdapter();
        ThreadBridgeRuntime.install(this);
    }
    private static void registerBlockAdapter() {
        synchronized (BLOCK_ADAPTER_LOCK) {
            if (blockAdapterRegistered) return;
            TestReadAdapterRegistry.register(new TestReadAdapter() {
                public String adapterId() { return "testkit.block"; }
                public int version() { return 1; }
                public String querySchema() { return "block-coordinate-v1"; }
                public String resultSchema() { return "block-data-snapshot-v1"; }
                public TestValue read(ServerReadView view, TestValue query) {
                    Object raw = query.toJsonValue(); if (!(raw instanceof Map<?, ?> m)) throw new IllegalArgumentException("testkit.block query must be an object");
                    if (m.size() != 3 || !m.containsKey("x") || !m.containsKey("y") || !m.containsKey("z")) throw new IllegalArgumentException("testkit.block query requires exactly x, y, and z");
                    return view.getBlockData(new BlockPos(number(m, "x"), number(m, "y"), number(m, "z")));
                }
                private int number(Map<?, ?> map, String name) {
                    Object value = map.get(name);
                    if (!(value instanceof Number number)) throw new IllegalArgumentException("testkit.block query requires integer " + name);
                    try { return new BigDecimal(number.toString()).intValueExact(); }
                    catch (NumberFormatException | ArithmeticException invalid) { throw new IllegalArgumentException("testkit.block query requires exact 32-bit integer " + name, invalid); }
                }
            });
            blockAdapterRegistered = true;
        }
    }

    public void clientPostTick() {
        clientTicks.incrementAndGet(); clientHeartbeat = System.nanoTime();
        if (!closing && !releaseRequested) applyDesiredInput();
        clientQueue.tick(ThreadBridgeRuntime.Target.CLIENT, clientTicks.get());
        if (shutdownReleaseRequested && !closeReleaseSignal.isDone()) closeReleaseSignal.releaseOnClientThread(this::releaseInputs);
        else if (releaseRequested) releaseInputs();
    }
    public void serverPostTick() { serverTicks.incrementAndGet(); serverHeartbeat = System.nanoTime(); serverQueue.tick(ThreadBridgeRuntime.Target.SERVER, serverTicks.get()); }
    @Override public ExecutionEnvironment environment() { return config.backend(); }
    @Override public long tick(ThreadBridgeRuntime.Target target) { return target == ThreadBridgeRuntime.Target.CLIENT ? clientTicks.get() : serverTicks.get(); }
    @Override public long heartbeatNanos(ThreadBridgeRuntime.Target target) { return target == ThreadBridgeRuntime.Target.CLIENT ? clientHeartbeat : serverHeartbeat; }
    @Override public boolean isTargetThread(ThreadBridgeRuntime.Target target) { return target == ThreadBridgeRuntime.Target.CLIENT ? minecraft.isSameThread() : server.isSameThread(); }
    @Override public ThreadBridgeRuntime.Target currentTarget() {
        if (minecraft.isSameThread()) return ThreadBridgeRuntime.Target.CLIENT;
        if (server.isSameThread()) return ThreadBridgeRuntime.Target.SERVER;
        return null;
    }
    @Override public boolean isClosing() { return terminated; }
    @Override public boolean acceptsSubmissions() { return !closing; }
    @Override public void onWaitCancelled(ThreadBridgeRuntime.Target target) { requestInputRelease(); }
    @Override public <T> CompletableFuture<T> submit(ThreadBridgeRuntime.Target target, Callable<T> action, long deadlineTick) { return queue(target).submit(action, deadlineTick); }
    @Override public CompletableFuture<Void> submitTicks(ThreadBridgeRuntime.Target target, int ticks, TickAction action, long deadlineTick) { return queue(target).submitTicks(ticks, action, deadlineTick); }
    private TickQueue queue(ThreadBridgeRuntime.Target target) { return target == ThreadBridgeRuntime.Target.CLIENT ? clientQueue : serverQueue; }

    @Override public SaveRef loadFromSave(SaveRef save) {
        if (config.fixtureWorldId() == null || !config.fixtureWorldId().equals(save.id())) throw new FixtureSwitchNotSupported("SaveRef does not identify the preloaded fixture copy");
        boolean sameDirectory = callServer(() -> {
            Path expected = config.fixturePath() == null
                    ? minecraft.gameDirectory.toPath().resolve("saves").resolve(config.fixtureWorldId())
                    : config.fixturePath().isAbsolute() ? config.fixturePath() : minecraft.gameDirectory.toPath().resolve(config.fixturePath());
            Path actual = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
            return expected.toRealPath().equals(actual.toRealPath());
        }, 200);
        if (!sameDirectory) throw new FixtureSwitchNotSupported("Current world directory does not match the preloaded fixture copy for SaveRef " + save.id());
        return save;
    }
    @Override public BlockDataSnapshot blockData(BlockPos pos, int timeoutTicks) { return serverRead(ServerReadQuery.domain("testkit.block", Map.of("x", pos.x(), "y", pos.y(), "z", pos.z())), timeoutTicks); }
    @Override @SuppressWarnings("unchecked") public <T extends TestValue> T serverRead(ServerReadQuery<T> query, int timeoutTicks) {
        TestValue result = callServer(() -> {
            TestReadAdapter adapter = TestReadAdapterRegistry.global().requireAdapter(query.adapterId());
            return adapter.read(new ServerReadView() {
            @Override public BlockDataSnapshot getBlockData(BlockPos pos) { return snapshotBlock(pos); }
            @Override public <R extends TestValue> R getDomainSnapshot(String adapterId, TestValue value) {
                try { return (R) TestReadAdapterRegistry.global().requireAdapter(adapterId).read(this, value); }
                catch (Exception e) { throw runtime(e); }
            }
            }, query.query());
        }, timeoutTicks);
        return (T) result;
    }
    private BlockDataSnapshot snapshotBlock(BlockPos pos) {
        net.minecraft.core.BlockPos target = new net.minecraft.core.BlockPos(pos.x(), pos.y(), pos.z());
        BlockState state = serverPlayer.serverLevel().getBlockState(target);
        Map<String, String> props = new java.util.TreeMap<>();
        state.getValues().forEach((property, value) -> props.put(property.getName(), propertyName(property, value)));
        BlockEntity blockEntity = serverPlayer.serverLevel().getBlockEntity(target);
        TestValue nbt = null;
        if (blockEntity != null) {
            net.minecraft.nbt.CompoundTag saved = blockEntity.saveWithoutMetadata(server.registryAccess());
            Map<String, Object> persistent = new java.util.TreeMap<>();
            for (String key : BLOCK_ENTITY_FIELDS) if (saved.contains(key)) persistent.put(key, nbtJson(saved.get(key)));
            if (!persistent.isEmpty()) nbt = TestValue.of(persistent);
        }
        return new BlockDataSnapshot(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), props, nbt);
    }
    @SuppressWarnings({"rawtypes", "unchecked"}) private static String propertyName(Property property, Comparable value) { return property.getName(value); }
    private static Object nbtJson(net.minecraft.nbt.Tag tag) {
        if (tag instanceof net.minecraft.nbt.CompoundTag compound) { Map<String, Object> result = new java.util.TreeMap<>(); compound.getAllKeys().forEach(key -> result.put(key, nbtJson(compound.get(key)))); return result; }
        if (tag instanceof net.minecraft.nbt.ListTag list) { List<Object> result = new ArrayList<>(); for (int i = 0; i < list.size(); i++) result.add(nbtJson(list.get(i))); return result; }
        if (tag instanceof net.minecraft.nbt.NumericTag number) return number.getAsNumber();
        if (tag instanceof net.minecraft.nbt.StringTag string) return string.getAsString();
        if (tag instanceof net.minecraft.nbt.ByteArrayTag bytes) { List<Byte> result = new ArrayList<>(); for (byte b : bytes.getAsByteArray()) result.add(b); return result; }
        if (tag instanceof net.minecraft.nbt.IntArrayTag ints) { List<Integer> result = new ArrayList<>(); for (int v : ints.getAsIntArray()) result.add(v); return result; }
        if (tag instanceof net.minecraft.nbt.LongArrayTag longs) { List<Long> result = new ArrayList<>(); for (long v : longs.getAsLongArray()) result.add(v); return result; }
        return tag.getAsString();
    }
    @Override public void serverTick(int timeoutTicks) { serverTicks(1, () -> {}); }
    @Override public List<EntityRef> entities(EntityQuery query, int timeoutTicks) { return callServer(() -> allEntities().stream().filter(e -> BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(query.typeId())).map(ClientServerBackend::ref).toList(), timeoutTicks); }
    @Override public Optional<EntityRef> nearest(String typeId, double radius, int timeoutTicks) { return callServer(() -> allEntities().stream().filter(e -> BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(typeId)).filter(e -> e.distanceToSqr(serverPlayer) <= radius * radius).min(Comparator.comparingDouble(e -> e.distanceToSqr(serverPlayer))).map(ClientServerBackend::ref), timeoutTicks); }
    private List<Entity> allEntities() { List<Entity> list = new ArrayList<>(); serverPlayer.serverLevel().getAllEntities().forEach(list::add); return list; }
    private static EntityRef ref(Entity entity) { return new EntityRef(entity.getUUID(), BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(), new Vec3(entity.getX(), entity.getY(), entity.getZ()), Optional.empty()); }
    private Entity resolve(EntityRef reference) {
        int candidates = 0; Entity matched = null; String cause = "uuid-not-found";
        Entity entity = serverPlayer.serverLevel().getEntity(reference.uuid());
        if (entity != null) {
            candidates = 1;
            if (entity.isRemoved()) cause = "entity-removed";
            else if (entity instanceof LivingEntity living && !living.isAlive()) cause = "entity-not-alive";
            else if (!BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(reference.typeId())) cause = "type-mismatch";
            else { matched = entity; cause = "resolved"; }
        }
        if (candidates != 1 || matched == null) throw new TestFailure(null, null, TestValue.of(Map.of("uuid", reference.uuid().toString(), "typeId", reference.typeId())), TestValue.of(Map.of("candidateCount", candidates, "cause", cause)), null, "TARGET_NOT_RESOLVED: expected exact UUID/type; actual candidateCount=" + candidates + ", cause=" + cause);
        return matched;
    }

    @Override public void teleport(Vec3 pos, int timeoutTicks) {
        sink.movement("teleport", pos, null, null);
        TeleportSample sample = callServer(() -> {
            serverPlayer.teleportTo(pos.x(), pos.y(), pos.z());
            Vec3 received = vector(serverPlayer.position());
            sink.movement("teleport", pos, received, null);
            return new TeleportSample(readInt(serverPlayer.connection, "awaitingTeleport"), received);
        }, timeoutTicks);
        sink.movement("teleport", pos, sample.serverReceived, null);
        awaitTeleportAck(sample.id, timeoutTicks);
        Vec3 actual = callServer(() -> vector(serverPlayer.position()), timeoutTicks);
        sink.movement("teleport", pos, sample.serverReceived, actual);
        if (!samePosition(pos, actual)) throw new TestFailure(null, null, TestValue.of(pos), TestValue.of(actual), null, "TELEPORT_POSITION_MISMATCH: requested=" + pos + " actual=" + actual);
        try {
            net.minecraft.world.phys.Vec3 clientSample = callClient(() -> minecraft.player.position(), timeoutTicks);
            sink.note(null, "TELEPORT_CLIENT_ACK_SAMPLE", "Client position observed after matching acknowledgement: " + vector(clientSample), List.of());
        } catch (Throwable failure) {
            sink.note(null, "TELEPORT_CLIENT_SAMPLE_FAILED", failure.toString(), List.of());
        }
    }
    private static boolean samePosition(Vec3 requested, Vec3 actual) { return Math.abs(requested.x() - actual.x()) <= 1.0e-5 && Math.abs(requested.y() - actual.y()) <= 1.0e-5 && Math.abs(requested.z() - actual.z()) <= 1.0e-5; }
    private void awaitTeleportAck(int expectedId, int timeoutTicks) {
        try { ThreadBridgeRuntime.ticks(ThreadBridgeRuntime.Target.SERVER, timeoutTicks, () -> { int active = readInt(serverPlayer.connection, "awaitingTeleport"); Object pending = readField(serverPlayer.connection, "awaitingPositionFromClient"); if (active != expectedId) throw new TestFailure("TELEPORT_ACK_MISMATCH: expected id=" + expectedId + " actual=" + active); if (pending == null) throw new AckObserved(); }); }
        catch (AckObserved ack) { return; }
        catch (Exception e) { throw runtime(e); }
        throw new TestFailure("TELEPORT_ACK_TIMEOUT: matching position acknowledgement was not observed");
    }
    @Override public void moveToward(Vec3 direction, int timeoutTicks) { requireNonZero(direction); callClient(() -> { desiredInput = desiredInput.withMove(direction); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public void stopMoving(int timeoutTicks) { callClient(() -> { desiredInput = desiredInput.withMove(null); setKey("key.forward", false); setKey("key.back", false); setKey("key.left", false); setKey("key.right", false); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public void lookAt(BlockPos pos, int timeoutTicks) { callServer(() -> { serverPlayer.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(pos.x()+0.5, pos.y()+0.5, pos.z()+0.5)); return null; }, timeoutTicks); }
    @Override public void useItemOn(BlockPos pos, int timeoutTicks) {
        sink.note(null, "SERVER_DIRECT_USE_ITEM_ON", "Executed ServerPlayerGameMode.useItemOn on the integrated server.", List.of("CLIENT_BLOCK_PREDICTION", "CLIENT_OS_INPUT", "REAL_USE_ITEM_ON_PACKET_SEQUENCE"));
        long sequence = callClient(this::clientSequence, timeoutTicks);
        callServer(() -> {
                net.minecraft.core.BlockPos block = new net.minecraft.core.BlockPos(pos.x(), pos.y(), pos.z()); ServerLevel level = serverPlayer.serverLevel();
                if (!serverPlayer.canInteractWithBlock(block, 1.0)) throw new TestFailure("BLOCK_OUT_OF_REACH: " + pos);
                net.minecraft.world.phys.Vec3 hitPosition = new net.minecraft.world.phys.Vec3(pos.x()+0.5, pos.y()+1.0, pos.z()+0.5);
                net.minecraft.world.phys.Vec3 fromCenter = hitPosition.subtract(net.minecraft.world.phys.Vec3.atCenterOf(block));
                if (Math.abs(fromCenter.x) >= 1.0000001 || Math.abs(fromCenter.y) >= 1.0000001 || Math.abs(fromCenter.z) >= 1.0000001) throw new TestFailure("BLOCK_HIT_OUT_OF_BOUNDS: " + pos);
                serverPlayer.connection.ackBlockChangesUpTo((int) sequence);
                if (!level.mayInteract(serverPlayer, block)) throw new TestFailure("BLOCK_INTERACTION_DENIED: mayInteract returned false for " + pos);
                BlockHitResult hit = new BlockHitResult(hitPosition, Direction.UP, block, false); ItemStack stack = serverPlayer.getMainHandItem();
                InteractionResult result = serverPlayer.gameMode.useItemOn(serverPlayer, level, stack, InteractionHand.MAIN_HAND, hit);
                if (result.consumesAction()) net.minecraft.advancements.CriteriaTriggers.ANY_BLOCK_USE.trigger(serverPlayer, block, stack.copy());
                if (result.shouldSwing()) serverPlayer.swing(InteractionHand.MAIN_HAND, true);
                serverPlayer.connection.send(new ClientboundBlockUpdatePacket(level, block));
                serverPlayer.connection.send(new ClientboundBlockUpdatePacket(level, block.relative(Direction.UP)));
                return null;
        }, timeoutTicks);
    }
    @Override public void useItem(int timeoutTicks) {
        sink.note(null, "SERVER_DIRECT_USE_ITEM", "Executed ServerPlayerGameMode.useItem on the integrated server.", List.of("CLIENT_ITEM_PREDICTION", "CLIENT_OS_INPUT", "REAL_USE_ITEM_PACKET_SEQUENCE"));
        long sequence = callClient(this::clientSequence, timeoutTicks);
        callServer(() -> { ServerLevel level = serverPlayer.serverLevel(); ItemStack stack = serverPlayer.getMainHandItem(); serverPlayer.connection.ackBlockChangesUpTo((int) sequence); if (!stack.isEmpty() && stack.isItemEnabled(level.enabledFeatures())) { InteractionResult result = serverPlayer.gameMode.useItem(serverPlayer, level, stack, InteractionHand.MAIN_HAND); if (result.shouldSwing()) serverPlayer.swing(InteractionHand.MAIN_HAND, true); } return null; }, timeoutTicks);
    }
    @Override public void attack(EntityRef reference, int timeoutTicks) {
        boolean secondaryAction = callClient(() -> minecraft.player.isShiftKeyDown(), timeoutTicks);
        try { callServer(() -> {
        serverPlayer.setShiftKeyDown(secondaryAction);
        Entity target = resolve(reference); ServerLevel level = serverPlayer.serverLevel();
        if (target instanceof ItemEntity || target instanceof ExperienceOrb || target == serverPlayer
                || (target instanceof AbstractArrow arrow && !arrow.isAttackable())) throw new TestFailure("TARGET_NOT_ATTACKABLE: " + reference.uuid());
        if (!level.getWorldBorder().isWithinBounds(target.blockPosition())) throw new TestFailure("TARGET_OUTSIDE_WORLD_BORDER: " + reference.uuid());
        if (!serverPlayer.canInteractWithEntity(target.getBoundingBox(), 1.0)) throw new TestFailure("TARGET_OUT_OF_REACH: " + reference.uuid());
        ItemStack stack = serverPlayer.getItemInHand(InteractionHand.MAIN_HAND);
        if (!stack.isItemEnabled(level.enabledFeatures())) throw new TestFailure("ITEM_DISABLED: main-hand item is disabled in this world");
        serverPlayer.attack(target); return null;
    }, timeoutTicks); } finally { sink.note(null, "SERVER_DIRECT_ATTACK", "Executed ServerPlayer.attack on the integrated server.", List.of("CLIENT_ATTACK_PREDICTION", "CLIENT_OS_INPUT", "REAL_ATTACK_PACKET")); } }
    @Override public void breakBlock(BlockPos pos, int timeoutTicks) { callServer(() -> { net.minecraft.core.BlockPos block = new net.minecraft.core.BlockPos(pos.x(), pos.y(), pos.z()); if (!serverPlayer.canInteractWithBlock(block, 1.0) || !serverPlayer.serverLevel().mayInteract(serverPlayer, block)) throw new TestFailure("BLOCK_BREAK_DENIED: " + pos); serverPlayer.gameMode.destroyBlock(block); return null; }, timeoutTicks); }
    @Override public void interactEntity(EntityRef reference, int timeoutTicks) {
        boolean secondaryAction = callClient(() -> minecraft.player.isShiftKeyDown(), timeoutTicks);
        try { callServer(() -> {
        serverPlayer.setShiftKeyDown(secondaryAction);
        Entity target = resolve(reference); ServerLevel level = serverPlayer.serverLevel();
        if (!level.getWorldBorder().isWithinBounds(target.blockPosition())) throw new TestFailure("TARGET_OUTSIDE_WORLD_BORDER: " + reference.uuid());
        if (!serverPlayer.canInteractWithEntity(target.getBoundingBox(), 1.0)) throw new TestFailure("TARGET_OUT_OF_REACH: " + reference.uuid());
        ItemStack stack = serverPlayer.getItemInHand(InteractionHand.MAIN_HAND);
        if (stack.isItemEnabled(level.enabledFeatures())) {
            ItemStack before = stack.copy();
            InteractionResult result = serverPlayer.interactOn(target, InteractionHand.MAIN_HAND);
            if (result.consumesAction()) {
                net.minecraft.advancements.CriteriaTriggers.PLAYER_INTERACTED_WITH_ENTITY.trigger(serverPlayer, result.indicateItemUse() ? before : ItemStack.EMPTY, target);
                if (result.shouldSwing()) serverPlayer.swing(InteractionHand.MAIN_HAND, true);
            }
        }
        return null;
    }, timeoutTicks); } finally { sink.note(null, "SERVER_DIRECT_INTERACT_ENTITY", "Executed Player.interactOn on the integrated server.", List.of("CLIENT_ENTITY_PREDICTION", "CLIENT_OS_INPUT", "REAL_INTERACT_PACKET_SEQUENCE")); } }
    @Override public void jump(int timeoutTicks) { callClient(() -> { desiredInput = desiredInput.withJumpOnce(); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public void sneak(boolean enabled, int timeoutTicks) { callClient(() -> { desiredInput = desiredInput.withSneak(enabled); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public void sprint(boolean enabled, int timeoutTicks) { callClient(() -> { desiredInput = desiredInput.withSprint(enabled); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public void jumpRepeatedly(boolean enabled, int timeoutTicks) { callClient(() -> { desiredInput = desiredInput.withRepeatedJump(enabled); return null; }, timeoutTicks); sink.movement("input", null, null, null); }
    @Override public int getItem(ItemId id, int count, int timeoutTicks) { if (count <= 0) throw new IllegalArgumentException("count must be positive"); return callServer(() -> { ResourceLocation key = ResourceLocation.tryParse(id.value()); if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) throw new TestFailure("UNKNOWN_ITEM: " + id.value()); var item = BuiltInRegistries.ITEM.get(key); if (count > item.getDefaultMaxStackSize()) throw new TestFailure("ITEM_COUNT_EXCEEDS_STACK_LIMIT: " + count); Inventory inventory = serverPlayer.getInventory(); for (int i = 0; i < 9; i++) if (inventory.getItem(i).isEmpty()) { inventory.setItem(i, new ItemStack(item, count)); inventory.setChanged(); serverPlayer.containerMenu.broadcastChanges(); return i; } throw new TestFailure("HOTBAR_FULL: no empty hotbar slot"); }, timeoutTicks); }
    @Override public void selectSlot(int index, int timeoutTicks) { if (index < 0 || index > 8) throw new IllegalArgumentException("hotbar slot must be 0..8"); callServer(() -> { serverPlayer.getInventory().selected = index; serverPlayer.connection.send(new ClientboundSetCarriedItemPacket(index)); return null; }, timeoutTicks); }
    @Override public void drop(boolean wholeStack, int timeoutTicks) { callServer(() -> { serverPlayer.drop(wholeStack); return null; }, timeoutTicks); }
    @Override public Vec3 selfPos(int timeoutTicks) { return callServer(() -> vector(serverPlayer.position()), timeoutTicks); }
    @Override public Vec3 selfEyePos(int timeoutTicks) { return callServer(() -> vector(serverPlayer.getEyePosition()), timeoutTicks); }
    @Override public PlayerRotation selfRotation(int timeoutTicks) { return callServer(() -> new PlayerRotation(serverPlayer.getYRot(), serverPlayer.getXRot()), timeoutTicks); }
    @Override public PlayerSnapshot selfSnapshot(int timeoutTicks) { return callServer(() -> new PlayerSnapshot(vector(serverPlayer.position()), vector(serverPlayer.getEyePosition()), serverPlayer.getYRot(), serverPlayer.getXRot()), timeoutTicks); }

    @Override public void tap(LogicalKey key, int timeoutTicks) {
        String name = ClientInputBindings.name(key);
        try { callClient(() -> { KeyMapping mapping = resolve(name); ClientInputBindings.press(() -> mapping.setDown(true), () -> KeyMapping.click(mapping.getKey())); heldKeyNames.add(name); return null; }, timeoutTicks); clientTicks(1, () -> setKey(name, false)); }
        finally { releaseKey(name, timeoutTicks); }
    }
    @Override public void hold(LogicalKey key, int ticks, int timeoutTicks) { holdControl(ClientInputBindings.name(key), ticks, timeoutTicks); }
    @Override public void release(LogicalKey key, int timeoutTicks) { releaseKeyStrict(ClientInputBindings.name(key), timeoutTicks); }
    @Override public void tap(LogicalBinding binding, int timeoutTicks) {
        String name = binding.optionsKeyName();
        try { callClient(() -> { KeyMapping mapping = resolve(name); ClientInputBindings.press(() -> mapping.setDown(true), () -> KeyMapping.click(mapping.getKey())); heldKeyNames.add(name); return null; }, timeoutTicks); clientTicks(1, () -> setKey(name, false)); }
        finally { releaseKey(name, timeoutTicks); }
    }
    @Override public void hold(LogicalBinding binding, int ticks, int timeoutTicks) { holdControl(binding.optionsKeyName(), ticks, timeoutTicks); }
    @Override public void release(LogicalBinding binding, int timeoutTicks) { releaseKeyStrict(binding.optionsKeyName(), timeoutTicks); }
    @Override public void click(MouseButton button, int timeoutTicks) {
        try { mouse(button, GLFW.GLFW_PRESS, timeoutTicks); clientTicks(1, () -> {}); }
        finally { releaseMouse(button, timeoutTicks); }
    }
    @Override public void hold(MouseButton button, int ticks, int timeoutTicks) {
        try { mouse(button, GLFW.GLFW_PRESS, timeoutTicks); clientTicks(ticks, () -> {}); }
        finally { releaseMouse(button, timeoutTicks); }
    }
    @Override public void release(MouseButton button, int timeoutTicks) { mouse(button, GLFW.GLFW_RELEASE, timeoutTicks); }
    @Override public void moveMouse(int dx, int dy, int timeoutTicks) { callClient(() -> { try { Field x = minecraft.mouseHandler.getClass().getDeclaredField("accumulatedDX"); Field y = minecraft.mouseHandler.getClass().getDeclaredField("accumulatedDY"); x.setAccessible(true); y.setAccessible(true); x.setDouble(minecraft.mouseHandler, x.getDouble(minecraft.mouseHandler) + dx); y.setDouble(minecraft.mouseHandler, y.getDouble(minecraft.mouseHandler) + dy); minecraft.mouseHandler.handleAccumulatedMovement(); } catch (ReflectiveOperationException e) { throw new TestFailure("MOUSE_LOOK_UNAVAILABLE: " + e); } return null; }, timeoutTicks); }
    private void holdControl(String optionsKeyName, int ticks, int timeoutTicks) {
        AtomicBoolean firstTick = new AtomicBoolean(true);
        try { clientTicks(ticks, () -> { KeyMapping mapping = resolve(optionsKeyName); ClientInputBindings.holdTick(firstTick, () -> mapping.setDown(true), () -> KeyMapping.click(mapping.getKey())); heldKeyNames.add(optionsKeyName); }); }
        finally { releaseKey(optionsKeyName, timeoutTicks); }
    }
    private void releaseKey(String name, int timeoutTicks) {
        try { callClient(() -> { setKey(name, false); return null; }, timeoutTicks); }
        catch (Exception ignored) { requestInputRelease(); }
    }
    private void releaseKeyStrict(String name, int timeoutTicks) {
        try { callClient(() -> { setKey(name, false); return null; }, timeoutTicks); }
        catch (Exception failure) { requestInputRelease(); throw runtime(failure); }
    }
    private void releaseMouse(MouseButton button, int timeoutTicks) {
        try { mouse(button, GLFW.GLFW_RELEASE, timeoutTicks); }
        catch (Exception ignored) { requestInputRelease(); }
    }
    private void requestInputRelease() { releaseRequested = true; }
    private void mouse(MouseButton button, int action, int timeoutTicks) {
        callClient(() -> { mouseOnClient(button, action); return null; }, timeoutTicks);
    }
    private void mouseOnClient(MouseButton button, int action) {
        try {
            Method press = minecraft.mouseHandler.getClass().getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
            press.setAccessible(true);
            press.invoke(minecraft.mouseHandler, minecraft.getWindow().getWindow(), button == MouseButton.LEFT ? 0 : button == MouseButton.RIGHT ? 1 : 2, action, 0);
            if (action == GLFW.GLFW_PRESS) heldMouseButtons.add(button); else heldMouseButtons.remove(button);
        } catch (ReflectiveOperationException e) { throw new TestFailure("MOUSE_INPUT_UNAVAILABLE: " + e); }
    }
    private KeyMapping resolve(String name) { return ClientInputBindings.resolve(java.util.Arrays.asList(minecraft.options.keyMappings), name, KeyMapping::getName); }
    private void setKey(String name, boolean down) { resolve(name).setDown(down); if (down) heldKeyNames.add(name); else heldKeyNames.remove(name); }
    private void applyDesiredInput() {
        DesiredInput state = desiredInput; if (minecraft.player == null) return;
        if (state.direction != null) {
            ClientInputVector keys = ClientInputVector.forDirection(state.direction, minecraft.player.getYRot());
            setKey("key.forward", keys.forward()); setKey("key.back", keys.back());
            setKey("key.left", keys.left()); setKey("key.right", keys.right());
        }
        setKey("key.sneak", state.sneak); setKey("key.sprint", state.sprint);
        setKey("key.jump", state.jump || state.repeatedJump || state.jumpOnce);
        if (state.jumpOnce) desiredInput = state.withJumpOnce(false);
    }
    private void releaseInputs() {
        desiredInput = new DesiredInput();
        ClientInputBindings.release(java.util.Arrays.asList(minecraft.options.keyMappings), heldKeyNames, KeyMapping::getName, mapping -> mapping.setDown(false));
        for (MouseButton button : List.copyOf(heldMouseButtons)) try { mouseOnClient(button, GLFW.GLFW_RELEASE); } catch (RuntimeException ignored) { heldMouseButtons.remove(button); }
        releaseRequested = false;
    }
    private static void requireNonZero(Vec3 v) { if (v.x() == 0 && v.y() == 0 && v.z() == 0) throw new IllegalArgumentException("direction must not be zero"); }
    @Override public int mipmapLevels(int timeoutTicks) {
        return callClient(() -> minecraft.options.mipmapLevels().get(), timeoutTicks);
    }

    @Override public void setMipmapLevels(int levels, int timeoutTicks) {
        callClient(() -> { minecraft.options.mipmapLevels().set(levels); minecraft.options.save(); return null; }, timeoutTicks);
    }

    @Override public void reloadResources(int timeoutTicks) {
        long budgetNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(5_000L, (long) timeoutTicks * 250L));
        long deadline = System.nanoTime() + budgetNanos;
        CompletableFuture<Void> reload = callClient(minecraft::reloadResourcePacks, timeoutTicks);
        try {
            reload.get(remainingMillis(deadline), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            throw new TestFailure("RESOURCE_RELOAD_TIMEOUT: resource reload did not finish within " + timeoutTicks + " ticks");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new TestFailure("RESOURCE_RELOAD_INTERRUPTED: " + interrupted);
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new TestFailure("RESOURCE_RELOAD_FAILED: " + cause);
        }
        // The reload future completes before LoadingOverlay's ~2s fade-out; wait for the overlay
        // so subsequent render/tick steps observe the normal world again.
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new TestFailure("RESOURCE_RELOAD_TIMEOUT: resource reload completed but the loading overlay did not clear within " + timeoutTicks + " ticks");
            }
            boolean cleared = callClient(() -> Minecraft.getInstance().getOverlay() == null, 1);
            if (cleared) return;
            try {
                Thread.sleep(25L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new TestFailure("RESOURCE_RELOAD_INTERRUPTED: " + interrupted);
            }
        }
    }

    private static long remainingMillis(long deadlineNanos) {
        return Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
    }

    @Override public ShaderState shaderState(int timeoutTicks) {
        return callClient(IrisSettingsBridge::state, timeoutTicks);
    }

    @Override public void setShadersEnabled(boolean enabled, int timeoutTicks) {
        callClient(() -> { IrisSettingsBridge.setShadersEnabled(enabled); return null; }, timeoutTicks);
    }

    @Override public EvidenceRef capture(String stepName) {
        if (screenshotPath != null) return new EvidenceRef(screenshotPath);
        try {
            FrameSample sample = callClient(() -> { RenderTarget target = minecraft.getMainRenderTarget(); byte[] bytes = RgbaReadback.copy(new FrameTexture(target.frameBufferId, target.getColorTextureId(), target.width, target.height)); Vec3 pos = minecraft.player == null ? null : vector(minecraft.player.position()); PlayerRotation rotation = minecraft.player == null ? null : new PlayerRotation(minecraft.player.getYRot(), minecraft.player.getXRot()); return new FrameSample(bytes, target.width, target.height, pos, rotation, clientTicks.get()); }, 20);
            String filename = "01-" + slug(stepName) + "-t" + sample.tick + "-" + Instant.now().toString().replace(":", "").replace("-", "") + ".png";
            Path directory = config.reportDir().resolve("screenshots"); Files.createDirectories(directory); Path output = directory.resolve(filename);
            BufferedImage image = new BufferedImage(sample.width, sample.height, BufferedImage.TYPE_INT_ARGB); for (int y = 0, i = 0; y < sample.height; y++) for (int x = 0; x < sample.width; x++, i += 4) image.setRGB(x, y, ((sample.bytes[i+3]&255)<<24)|((sample.bytes[i]&255)<<16)|((sample.bytes[i+1]&255)<<8)|(sample.bytes[i+2]&255));
            ImageIO.write(image, "png", output.toFile()); screenshotBytes = sample.bytes; screenshotPath = "screenshots/" + filename;
            sink.screenshot(new ReportModels.Screenshot(stepName, screenshotPath, ReportModels.CaptureStatus.SUCCESS, Instant.now().toString(), sample.tick, sample.width, sample.height, sample.pos == null ? null : new ReportModels.Vec3(sample.pos.x(), sample.pos.y(), sample.pos.z()), sample.rotation == null ? null : new ReportModels.PlayerRotation(sample.rotation.yaw(), sample.rotation.pitch()), null));
            return new EvidenceRef(screenshotPath);
        } catch (Throwable failure) {
            sink.screenshot(new ReportModels.Screenshot(stepName, null, ReportModels.CaptureStatus.FAILED, null, clientTicks.get(), null, null, null, null, failure.toString()));
            sink.note(stepName, "SCREENSHOT_FAILED", failure.toString(), List.of()); return new EvidenceRef("screenshots/capture-failed.png");
        }
    }
    private static String slug(String value) { return value.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""); }
    private long clientSequence() {
        try { java.lang.reflect.Method accessor = minecraft.level.getClass().getDeclaredMethod("getBlockStatePredictionHandler"); accessor.setAccessible(true); Object handler = accessor.invoke(minecraft.level); return (Integer) handler.getClass().getMethod("currentSequence").invoke(handler); }
        catch (ReflectiveOperationException e) { throw new TestFailure("PREDICTION_SEQUENCE_UNAVAILABLE: " + e); }
    }
    private void clientTicks(int ticks, TickAction action) { try { ThreadBridgeRuntime.ticks(ThreadBridgeRuntime.Target.CLIENT, ticks, action); } catch (Exception e) { throw runtime(e); } }
    private void serverTicks(int ticks, TickAction action) { try { ThreadBridgeRuntime.ticks(ThreadBridgeRuntime.Target.SERVER, ticks, action); } catch (Exception e) { throw runtime(e); } }
    private <T> T callClient(Callable<T> callback, int ticks) { try { return ThreadBridgeRuntime.call(ThreadBridgeRuntime.Target.CLIENT, callback, ticks); } catch (Exception e) { throw runtime(e); } }
    private <T> T callServer(Callable<T> callback, int ticks) { try { return ThreadBridgeRuntime.call(ThreadBridgeRuntime.Target.SERVER, callback, ticks); } catch (Exception e) { throw runtime(e); } }
    static RuntimeException runtime(Exception e) {
        return ExceptionRelay.unchecked(e);
    }
    private static Vec3 vector(net.minecraft.world.phys.Vec3 v) { return new Vec3(v.x, v.y, v.z); }
    private static net.minecraft.world.phys.Vec3 mc(Vec3 v) { return new net.minecraft.world.phys.Vec3(v.x(), v.y(), v.z()); }
    private static Object readField(Object target, String name) { try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target); } catch (ReflectiveOperationException e) { throw new TestFailure("TELEPORT_ACK_UNOBSERVABLE: " + e); } }
    private static int readInt(Object target, String name) { Object value = readField(target, name); if (!(value instanceof Integer i)) throw new TestFailure("TELEPORT_ACK_UNOBSERVABLE: " + name); return (Integer) value; }

    public boolean close() {
        closing = true; desiredInput = new DesiredInput(); CompletableFuture<Void> clientDone = clientQueue.close(); CompletableFuture<Void> serverDone = serverQueue.close();
        shutdownReleaseRequested = true; releaseRequested = true;
        if (minecraft.isSameThread()) clientPostTick();
        boolean drained = true;
        try { closeReleaseSignal.await(clientDone, serverDone).get(2, TimeUnit.SECONDS); }
        catch (Exception failure) {
            drained = false;
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            clientQueue.cancel(); serverQueue.cancel();
        }
        terminated = true;
        ThreadBridgeRuntime.uninstall(this);
        if (!drained) System.err.println("TEST_FAIL phase=shutdown error=BRIDGE_DRAIN_TIMEOUT: callbacks or client input release did not finish within the two second drain budget");
        return drained;
    }
    private final class TickQueue {
        private final Deque<OneShot<?>> once = new ArrayDeque<>(); private final List<Repeated> repeated = new ArrayList<>(); private boolean ended; private CompletableFuture<Void> drained = new CompletableFuture<>();
        synchronized <T> CompletableFuture<T> submit(Callable<T> action, long deadline) { if (ended || closing) return CompletableFuture.failedFuture(new TargetThreadUnavailable("bridge is closing")); CompletableFuture<T> f = new CompletableFuture<>(); once.addLast(new OneShot<>(action, f, deadline)); return f; }
        synchronized CompletableFuture<Void> submitTicks(int ticks, TickAction action, long deadline) { if (ended || closing) return CompletableFuture.failedFuture(new TargetThreadUnavailable("bridge is closing")); CompletableFuture<Void> f = new CompletableFuture<>(); repeated.add(new Repeated(action, f, deadline, ticks)); return f; }
        void tick(ThreadBridgeRuntime.Target target, long tick) {
            Thread previous = owner.get(); owner.set(Thread.currentThread()); ThreadBridgeRuntime.Target previousTarget = ThreadBridgeRuntime.enter(target);
            try {
                while (true) { OneShot<?> task; synchronized (this) { task = once.pollFirst(); if (task == null) { if (closing && repeated.isEmpty()) drained.complete(null); break; } } run(task, tick, target); }
                synchronized (this) { for (Repeated task : List.copyOf(repeated)) { if (task.future.isDone()) { repeated.remove(task); continue; } if (tick > task.deadline) { task.future.completeExceptionally(new TestFailure("TIMEOUT: tick callback missed target tick deadline")); repeated.remove(task); continue; } try { task.action.run(); if (--task.remaining == 0) { task.future.complete(null); repeated.remove(task); } } catch (Throwable failure) { task.future.completeExceptionally(failure); repeated.remove(task); } } if (closing && once.isEmpty() && repeated.isEmpty()) drained.complete(null); }
            } finally { ThreadBridgeRuntime.leave(previousTarget); if (previous == null) owner.remove(); else owner.set(previous); }
        }
        @SuppressWarnings("unchecked") private <T> void run(OneShot<?> raw, long tick, ThreadBridgeRuntime.Target target) { OneShot<T> task = (OneShot<T>)raw; if (task.future.isDone()) return; if (tick > task.deadline) { task.future.completeExceptionally(new TestFailure("TIMEOUT: callback missed target tick deadline")); return; } try { task.future.complete(task.action.call()); } catch (Throwable failure) { task.future.completeExceptionally(failure); } }
        synchronized CompletableFuture<Void> close() { ended = true; for (Repeated task : repeated) task.future.completeExceptionally(new TargetThreadUnavailable("tick callback cancelled during close")); repeated.clear(); if (once.isEmpty()) drained.complete(null); return drained; }
        synchronized void cancel() { ended = true; for (OneShot<?> task : once) task.future.completeExceptionally(new TargetThreadUnavailable("callback cancelled during close")); once.clear(); for (Repeated task : repeated) task.future.completeExceptionally(new TargetThreadUnavailable("tick callback cancelled during close")); repeated.clear(); drained.complete(null); }
    }
    private final ThreadLocal<Thread> owner = new ThreadLocal<>();
    private record OneShot<T>(Callable<T> action, CompletableFuture<T> future, long deadline) {}
    private static final class Repeated { final TickAction action; final CompletableFuture<Void> future; final long deadline; int remaining; Repeated(TickAction action, CompletableFuture<Void> future, long deadline, int remaining) { this.action=action; this.future=future; this.deadline=deadline; this.remaining=remaining; } }
    private record TeleportSample(int id, Vec3 serverReceived) {}
    private static final class AckObserved extends RuntimeException {}
    private record FrameSample(byte[] bytes, int width, int height, Vec3 pos, PlayerRotation rotation, long tick) {}
    private static final class DesiredInput { final Vec3 direction; final boolean sneak,sprint,jump,repeatedJump,jumpOnce; DesiredInput(){this(null,false,false,false,false,false);} DesiredInput(Vec3 d,boolean s,boolean r,boolean j,boolean jr,boolean jo){direction=d;sneak=s;sprint=r;jump=j;repeatedJump=jr;jumpOnce=jo;} DesiredInput withMove(Vec3 d){return new DesiredInput(d,sneak,sprint,jump,repeatedJump,jumpOnce);} DesiredInput withSneak(boolean b){return new DesiredInput(direction,b,sprint,jump,repeatedJump,jumpOnce);} DesiredInput withSprint(boolean b){return new DesiredInput(direction,sneak,b,jump,repeatedJump,jumpOnce);} DesiredInput withRepeatedJump(boolean b){return new DesiredInput(direction,sneak,sprint,jump,b,jumpOnce);} DesiredInput withJumpOnce(){return new DesiredInput(direction,sneak,sprint,jump,repeatedJump,true);} DesiredInput withJumpOnce(boolean b){return new DesiredInput(direction,sneak,sprint,jump,repeatedJump,b);} }
}
