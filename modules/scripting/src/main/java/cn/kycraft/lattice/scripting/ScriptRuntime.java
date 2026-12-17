package cn.kycraft.lattice.scripting;

import com.mojang.logging.LogUtils;
import jakarta.inject.Inject;
import cn.kycraft.lattice.core.resource.ScopedResourceManager;
import cn.kycraft.lattice.core.resource.ScopedResourcePackListener;
import cn.kycraft.lattice.core.resource.lifecycle.LogicalSide;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.scripting.discovery.PackageLoadingError;
import cn.kycraft.lattice.scripting.discovery.PackageSystem;
import cn.kycraft.lattice.scripting.discovery.ScriptPackage;
import cn.kycraft.lattice.scripting.discovery.ScriptThreadGroup;
import cn.kycraft.lattice.scripting.game.ScriptContentRegistration;
import cn.kycraft.lattice.scripting.game.ScriptGame;
import cn.kycraft.lattice.scripting.game.ScriptGameRuntime;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Per-resource-manager owner of script packages, engine threads and game-side scripting.
 *
 * <p>Each running server or client resource manager receives its own runtime. Reloads are
 * serialized through {@code reloadTail}: the previous thread group is shut down before a new
 * package scan begins, and superseded scans never clear a newer registry. Package discovery,
 * script execution and timers stay on dedicated script threads while game callbacks are posted
 * back to the owning host.</p>
 */
public class ScriptRuntime implements ScopedResourcePackListener {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final @Nullable MinecraftServer server;
    private final Map<UUID, ServerGame.BlockClick> blockClicks = new HashMap<>();
    private final Set<ServerGame> serverGames = ConcurrentHashMap.newKeySet();
    private final ScopedResourceManager resourceManager;
    private volatile ScriptThreadGroup rootThreadGroup;
    private volatile ScriptGameRuntime gameRuntime;
    private long reloadSequence;
    private volatile int serverStartedTick = -1;
    private boolean closed;
    private volatile boolean stopping;
    private CompletableFuture<Void> stoppingNotice = CompletableFuture.completedFuture(null);
    private CompletableFuture<Void> reloadTail = CompletableFuture.completedFuture(null);

    @Inject()
    PackageSystem packageSystem;

    @Inject()
    PackageRegistry packageRegistry;

    @Inject
    ScriptContentRegistration content;

    public ScriptRuntime(@Nullable MinecraftServer server, ScopedResourceManager resourceManager) {
        this.server = server;
        this.resourceManager = resourceManager;
    }

    /** Stops accepting work, retires the active game runtime and shuts down its script threads. */
    public void close() {
        ScriptThreadGroup old;
        synchronized (this) {
            closed = true;
            reloadSequence++;
            old = rootThreadGroup;
            rootThreadGroup = null;
            retireGame();
        }
        if (old != null) old.shutdown();
    }

    boolean isStopping() { return stopping; }

    void serverStarted(int tick) {
        serverStartedTick = tick;
        ScriptGameRuntime runtime = gameRuntime;
        if (runtime != null) runtime.serverStarted();
    }

    synchronized void beginServerStop() {
        if (closed || stopping) return;
        stopping = true;
        reloadSequence++;
        ScriptGameRuntime game = gameRuntime;
        if (game != null) stoppingNotice = game.beginStop();
    }

    void finishServerStop() {
        ScriptGameRuntime game = gameRuntime;
        CompletableFuture<Void> stopped = game == null ? CompletableFuture.completedFuture(null)
                : game.lifecycle("server.stopped");
        CompletableFuture.allOf(stoppingNotice, stopped).orTimeout(5, TimeUnit.SECONDS).whenComplete((ignored, failure) -> {
            if (failure != null) LOGGER.warn("Script server shutdown notification did not complete", failure);
            close();
        });
    }

    /**
     * Re-scans packages and recreates the script thread group for the reloaded packs.
     *
     * <p>Work is serialized behind any earlier reload. A reload that has been superseded before
     * it starts is skipped. Timeouts are observed for logging without unblocking the actual
     * shutdown barrier, so a stuck old engine cannot overlap the next scan.</p>
     */
    @Override
    public void onReloaded(ScopedResourceManager resourceManager) {
        List<ScopedPackResources> packs = List.copyOf(resourceManager.getPackResources());
        Set<ScopedPackResources> serverPacks = resourceManager.getServerSuppliedPacks();
        CompletableFuture<Void> scheduled;
        synchronized (this) {
            if (closed || stopping) return;
            long requested = ++reloadSequence;
            ScriptThreadGroup old = rootThreadGroup; rootThreadGroup = null;
            retireGame();
            CompletableFuture<Void> stopped = old == null ? CompletableFuture.completedFuture(null) : old.shutdown();
            // Serialize scans too: a superseded scan must not clear a newer scan's package registry.
            scheduled = reloadTail.handle((ignored, failure) -> null).thenCompose(ignored -> stopped)
                    .thenRunAsync(() -> {
                        synchronized (this) { if (closed || reloadSequence != requested) return; }
                        reloadLegacy(packs, serverPacks, requested);
                    });
            reloadTail = scheduled;
        }
        // Observe a timeout without completing the real shutdown barrier: a stuck old engine cannot
        // make the next reload overlap it, and the game thread never waits for that engine.
        scheduled.copy().orTimeout(5, TimeUnit.SECONDS).exceptionally(failure -> {
            LOGGER.error("Legacy script reload failed or is still waiting for engine shutdown", failure); return null;
        });
    }

    private void reloadLegacy(List<ScopedPackResources> packs, Set<ScopedPackResources> serverPacks, long requested) {
        // Legacy runtimes still share PackageSystem; serialize its mutable scan state off game threads.
        synchronized (packageSystem) { reloadLegacyExclusive(packs, serverPacks, requested); }
    }

    private void reloadLegacyExclusive(List<ScopedPackResources> packs, Set<ScopedPackResources> serverPacks, long requested) {
        packageSystem.init();
        packageRegistry.clear();
        PackageRegistry packages = new PackageRegistry();
        PackageRegistry gamePackages = server == null && !serverPacks.isEmpty() ? new PackageRegistry() : packages;
        List<ScopedPackResources> ordered = content.runtimePacks(packs);
        if (gamePackages != packages) ordered.sort(Comparator.comparing(serverPacks::contains));

        ScriptThreadGroup newGroup = new ScriptThreadGroup("ScriptRuntime", null);
        ScriptPackage newPackage = new ScriptPackage();

        for (ScopedPackResources packResource : ordered) {
            try {
                List<ResolvedPackage> discovered = packageSystem.scan(packResource, packages);
                LOGGER.info("[ScriptRuntime] Scanned pack '{}': found {} packages", packResource.getName(), discovered.size());
                for (ResolvedPackage pkg : discovered) {
                    packageRegistry.register(pkg);
                    if (gamePackages != packages && !serverPacks.contains(packResource)) gamePackages.register(pkg);
                    LOGGER.info("[ScriptRuntime] Discovered package '{}' (engine={})", pkg.info().name(), pkg.info().engine());
                    ScriptPackage scriptPkg = new ScriptPackage(pkg);
                    attachToParent(newPackage, scriptPkg);
                }
            } catch (PackageLoadingError error) {
                packageSystem.addLoadingError(error);
                LOGGER.error("Failed to load script package from resource pack: " + packResource.getName(), error);
            }
        }

        ScriptGameRuntime newGame = new ScriptGameRuntime(server, content, () -> serverStartedTick);
        synchronized (this) {
            if (closed || reloadSequence != requested) { newGroup.shutdown(); return; }
            rootThreadGroup = newGroup;
            gameRuntime = newGame;
        }
        try {
            LogicalSide side = server == null ? LogicalSide.CLIENT : LogicalSide.SERVER;
            CompletableFuture<Void> contentStarted = newPackage.startInGame(newGroup, side,
                    owner -> server == null && serverPacks.contains(owner.packResources()) ? packages : gamePackages,
                    owner -> server != null && content.isOwner(owner),
                    (owner, thread, engine) -> {
                        if (server != null) {
                            ServerGame legacy = new ServerGame(server, blockClicks);
                            serverGames.add(legacy);
                            thread.onTermination(() -> {
                                serverGames.remove(legacy);
                                legacy.close();
                            });
                            engine.registerGlobal("ServerGame", legacy);
                        }
                        String name = owner.info().name();
                        if (name == null || server == null && serverPacks.contains(owner.packResources())) return null;
                        ScriptGame game = newGame.attach(name, thread, engine, content.isOwner(owner), owner);
                        engine.registerGlobal("Game", game);
                        return game::activate;
                    });
            if (server != null) contentStarted.thenRun(() -> server.execute(() -> {
                synchronized (this) {
                    if (gameRuntime == newGame && reloadSequence == requested) content.activate(server, newGame);
                }
            }));
        }
        catch (RuntimeException failure) {
            synchronized (this) {
                if (rootThreadGroup == newGroup) {
                    rootThreadGroup = null;
                    retireGame();
                }
            }
            newGroup.shutdown(); throw failure;
        }
    }

    private void attachToParent(ScriptPackage root, ScriptPackage candidate) {
        if (candidate.getResolved() == null) {
            root.addChild(candidate);
            return;
        }

        String candidateRoot = candidate.getResolved().packRelativeRoot();
        for (ScriptPackage child : root.children()) {
            if (child.getResolved() == null) continue;
            if (candidate.getResolved().packResources() != child.getResolved().packResources()) continue;
            String childRoot = child.getResolved().packRelativeRoot();
            if (candidateRoot.startsWith(childRoot + "/")) {
                attachToParent(child, candidate);
                return;
            }
        }

        root.addChild(candidate);
    }

    public void tick() {
        if (server != null) blockClicks.values().removeIf(click -> server.getTickCount() - click.tick() > 4);
        ScriptGameRuntime game = gameRuntime;
        if (game != null) game.tick();
        ScriptThreadGroup group = rootThreadGroup;
        if (group != null) group.dispatchTick();
    }

    @Nullable ScriptGameRuntime gameRuntime() { return gameRuntime; }

    private void retireGame() {
        ScriptGameRuntime game = gameRuntime;
        gameRuntime = null;
        if (game != null) {
            if (server != null) content.retire(server, game);
            game.close();
        }
    }

    public void recordBlockClick(ServerPlayer player, BlockPos position) {
        if (server != null) blockClicks.put(player.getUUID(), new ServerGame.BlockClick(position.immutable(), server.getTickCount()));
    }

    void recordItemUse(ServerPlayer player, ItemStack stack) {
        for (ServerGame game : serverGames) game.recordItemUse(player, stack);
    }

    boolean preventsFallDamage(ServerPlayer player) {
        for (ServerGame game : serverGames) {
            if (game.preventsFallDamage(player)) return true;
        }
        return false;
    }
}
