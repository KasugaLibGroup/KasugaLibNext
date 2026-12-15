package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.ExecutionSinkForwarder;
import cn.kycraft.lattice.testkit.internal.RuntimeEnvironmentMetadata;
import cn.kycraft.lattice.testkit.internal.TestLaunchConfig;
import cn.kycraft.lattice.testkit.TestLifecycleWatchdog;
import cn.kycraft.lattice.testkit.report.ReportModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Client event owner for ready detection, fixture verification, and one runner launch. */
public final class TestProcessHost {
    private static final Duration WORLD_READY_BUDGET = Duration.ofSeconds(360);
    private static final ScheduledExecutorService WALL = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "lattice-testkit-world-ready-watchdog"); t.setDaemon(true); return t; });
    private static volatile Host active;
    private TestProcessHost() {}

    public static void arm() {
        if (active != null) return;
        TestLaunchConfig config;
        try { config = TestLaunchConfig.fromSystemProperties(); }
        catch (Throwable invalid) { System.err.println("TEST_FAIL phase=launch error=" + invalid); System.exit(1); return; }
        if (config == null) return;
        if (config.backend() == cn.kycraft.lattice.testkit.ExecutionEnvironment.GAMETEST) {
            failWithoutHost(config, ReportModels.FailurePhase.BACKEND_SELECTION, new IllegalStateException("GAMETEST is not supported by ClientServerBackend"));
            return;
        }
        Host host;
        try { host = new Host(config); }
        catch (Throwable failure) { failWithoutHost(config, ReportModels.FailurePhase.LAUNCH, failure); return; }
        if (active != null) return;
        active = host;
        try {
            NeoForge.EVENT_BUS.addListener(TestProcessHost::clientPost);
            NeoForge.EVENT_BUS.addListener(TestProcessHost::serverPost);
            host.readyWatch = WALL.schedule(() -> host.fail(ReportModels.FailurePhase.WORLD_READY, new IllegalStateException("WORLD_READY_TIMEOUT: no ready client world after 360 seconds")), WORLD_READY_BUDGET.toNanos(), TimeUnit.NANOSECONDS);
        } catch (Throwable failure) { host.fail(ReportModels.FailurePhase.LAUNCH, failure); }
    }

    private static void clientPost(ClientTickEvent.Post event) {
        Host host = active; if (host == null) return;
        Minecraft client = Minecraft.getInstance();
        if (host.backend != null) { host.backend.clientPostTick(); return; }
        if (host.finished.get()) return;
        try { host.environment = RuntimeEnvironmentMetadata.capture(client); }
        catch (Throwable failure) { host.fail(ReportModels.FailurePhase.LAUNCH, failure); return; }
        if (client.screen instanceof BackupConfirmScreen backup) {
            handleBackup(host, backup);
            return;
        }
        if (!ready(client)) return;
        IntegratedServer server = client.getSingleplayerServer();
        ServerPlayer player = server.getPlayerList().getPlayer(client.player.getUUID());
        try { verifyFixture(client, server, host.config); }
        catch (Throwable failure) { host.fail(ReportModels.FailurePhase.WORLD_READY, failure); return; }
        host.readyWatch.cancel(false);
        if (host.finished.get()) return;
        try {
            ExecutionSinkForwarder sink = new ExecutionSinkForwarder();
            ClientServerBackend backend = new ClientServerBackend(client, server, player, host.config, sink);
            host.backend = backend; host.server = server;
            Thread runnerThread = new Thread(() -> {
                int result = 1;
                TestRunner runner = null;
                try {
                    runner = new TestRunner(host.config, host.environment);
                    host.runner = runner;
                    result = runner.execute(backend, sink, host.lifecycleWatchdog);
                } catch (Throwable failure) {
                    if (runner == null) {
                        host.fail(ReportModels.FailurePhase.LAUNCH, failure);
                        return;
                    }
                    try { result = runner.failStartup(ReportModels.FailurePhase.EXECUTE, failure); }
                    catch (Throwable reportFailure) {
                        failure.addSuppressed(reportFailure);
                        System.err.println("TEST_FAIL phase=execute error=" + failure);
                        result = 1;
                    }
                } finally {
                    try { if (!backend.close()) result = 1; }
                    catch (Throwable closeFailure) {
                        System.err.println("TEST_FAIL phase=shutdown error=" + closeFailure);
                        result = 1;
                    }
                }
                host.finished.set(true);
                client.stop();
                System.exit(result);
            }, "lattice-test-runner");
            runnerThread.setDaemon(true);
            host.lifecycleWatchdog = TestLifecycleWatchdog.start(runnerThread);
            runnerThread.start();
        } catch (Throwable failure) {
            host.fail(ReportModels.FailurePhase.LAUNCH, failure);
        }
    }

    private static void serverPost(ServerTickEvent.Post event) {
        Host host = active;
        if (host != null && host.backend != null && event.getServer() == host.server) host.backend.serverPostTick();
    }

    private static boolean ready(Minecraft client) {
        if (client.level == null) return false;
        if (client.player == null) return false;
        IntegratedServer server = client.getSingleplayerServer();
        if (server == null) return false;
        ServerPlayer serverPlayer = server.getPlayerList().getPlayer(client.player.getUUID());
        if (serverPlayer == null) return false;
        if (client.player.level() == null || serverPlayer.level() == null) return false;
        if (client.screen != null) return false;
        return client.getOverlay() == null;
    }

    private static void handleBackup(Host host, BackupConfirmScreen screen) {
        if (host.backupPressed) {
            if (System.nanoTime() >= host.backupLeaveDeadline) host.fail(ReportModels.FailurePhase.WORLD_READY, new IllegalStateException("BACKUP_CONFIRM_NOT_DISMISSED: Create Backup and Load did not leave BackupConfirmScreen"));
            return;
        }
        List<Button> confirm = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents translation
                    && translation.getKey().equals("selectWorld.backupJoinConfirmButton")) confirm.add(button);
        }
        if (confirm.size() != 1) {
            host.fail(ReportModels.FailurePhase.WORLD_READY, new IllegalStateException("BACKUP_CONFIRM_BUTTON_INVALID: expected exactly one selectWorld.backupJoinConfirmButton, found=" + confirm.size()));
            return;
        }
        host.backupPressed = true;
        host.backupLeaveDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        confirm.getFirst().onPress();
    }

    private static void verifyFixture(Minecraft client, IntegratedServer server, TestLaunchConfig config) throws Exception {
        if (config.fixtureId() == null) return;
        if (config.fixtureWorldId() == null || config.fixtureDataVersion() == null || config.fixtureDimensions().isEmpty())
            throw new IllegalStateException("FIXTURE_WORLD_READY_METADATA_MISSING: id/worldId/DataVersion/dimensions are required");
        Path expectedWorld = config.fixturePath() == null
                ? client.gameDirectory.toPath().resolve("saves").resolve(config.fixtureWorldId())
                : config.fixturePath().isAbsolute() ? config.fixturePath() : client.gameDirectory.toPath().resolve(config.fixturePath());
        expectedWorld = expectedWorld.toRealPath();
        Path actualWorld = server.getWorldPath(LevelResource.ROOT).toRealPath();
        if (!expectedWorld.equals(actualWorld)) throw new IllegalStateException("FIXTURE_WORLD_PATH_MISMATCH: expected=" + expectedWorld + " actual=" + actualWorld);
        Path world = actualWorld;
        Path levelDat = world.resolve("level.dat");
        if (!Files.isRegularFile(levelDat)) throw new IllegalStateException("FIXTURE_LEVEL_DAT_MISSING: " + levelDat);
        CompoundTag root = NbtIo.readCompressed(levelDat, NbtAccounter.unlimitedHeap());
        CompoundTag data = root.contains("Data", 10) ? root.getCompound("Data") : root;
        int actualDataVersion = data.getInt("DataVersion");
        if (actualDataVersion != config.fixtureDataVersion()) throw new IllegalStateException("FIXTURE_DATA_VERSION_MISMATCH: expected=" + config.fixtureDataVersion() + " actual=" + actualDataVersion);
        Set<String> actualDimensions = new java.util.TreeSet<>();
        server.getAllLevels().forEach(level -> actualDimensions.add(level.dimension().location().toString()));
        if (!actualDimensions.equals(new java.util.TreeSet<>(config.fixtureDimensions()))) throw new IllegalStateException("FIXTURE_DIMENSIONS_MISMATCH: expected=" + config.fixtureDimensions() + " actual=" + actualDimensions);
    }

    private static void failWithoutHost(TestLaunchConfig config, ReportModels.FailurePhase phase, Throwable failure) {
        int exit = 1;
        try { exit = new TestRunner(config, RuntimeEnvironmentMetadata.capture(null)).failStartup(phase, failure); }
        catch (Throwable reportFailure) {
            if (reportFailure != failure) failure.addSuppressed(reportFailure);
            System.err.println("TEST_FAIL phase=" + phase.name().toLowerCase() + " error=" + failure);
        }
        safeStopClient();
        System.exit(exit == 0 ? 1 : exit);
    }

    private static void safeStopClient() {
        try {
            Minecraft client = Minecraft.getInstance();
            if (client != null) client.stop();
        } catch (Throwable stopFailure) { System.err.println("TEST_FAIL phase=shutdown error=" + stopFailure); }
    }

    private static final class Host {
        final TestLaunchConfig config; final AtomicBoolean finished = new AtomicBoolean();
        volatile TestRunner runner; volatile ReportModels.Environment environment; volatile TestLifecycleWatchdog lifecycleWatchdog;
        volatile ScheduledFuture<?> readyWatch; volatile ClientServerBackend backend; volatile IntegratedServer server; volatile boolean backupPressed; volatile long backupLeaveDeadline;
        Host(TestLaunchConfig config) { this.config=config; this.environment=RuntimeEnvironmentMetadata.capture(null); }
        void fail(ReportModels.FailurePhase phase, Throwable failure) {
            if (!finished.compareAndSet(false, true)) return;
            if (readyWatch != null) readyWatch.cancel(false);
            boolean drained = true;
            int exit = 1;
            try { drained = backend == null || backend.close(); }
            catch (Throwable closeFailure) { failure.addSuppressed(closeFailure); drained = false; }
            try {
                TestRunner activeRunner = runner;
                if (activeRunner == null) activeRunner = new TestRunner(config, environment == null ? RuntimeEnvironmentMetadata.capture(null) : environment);
                exit = activeRunner.failStartup(phase, failure);
            } catch (Throwable reportFailure) {
                if (reportFailure != failure) failure.addSuppressed(reportFailure);
                System.err.println("TEST_FAIL phase=" + phase.name().toLowerCase() + " error=" + failure);
                exit = 1;
            } finally {
                if (!drained || exit == 0) exit = 1;
                if (lifecycleWatchdog != null) lifecycleWatchdog.complete();
                safeStopClient();
                System.exit(exit);
            }
        }
    }
}
