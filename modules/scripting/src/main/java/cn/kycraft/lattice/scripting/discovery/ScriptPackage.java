package cn.kycraft.lattice.scripting.discovery;

import com.mojang.logging.LogUtils;
import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;
import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.lifecycle.LogicalSide;
import cn.kycraft.lattice.scripting.game.ScriptGameRegistry;
import cn.kycraft.lattice.scripting.resource.ScriptBlockRegistry;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.concurrent.atomic.AtomicBoolean;

public class ScriptPackage {

    private static final Logger LOGGER = LogUtils.getLogger();

    @lombok.Getter
    private final ResolvedPackage resolved;

    private final List<ScriptPackage> children = new ArrayList<>();

    @lombok.Getter
    private ScriptThreadGroup threadGroup;

    public ScriptPackage(ResolvedPackage resolved) {
        this.resolved = resolved;
    }

    public ScriptPackage() {
        this.resolved = null;
    }

    public boolean isRunnable() {
        return resolved != null;
    }

    @Nullable
    public PackageInfo info() {
        return resolved == null ? null : resolved.info();
    }

    @Nullable
    public ScriptEngineType<?> engine() {
        return resolved == null ? null : resolved.engine();
    }

    public void addChild(ScriptPackage child) {
        children.add(child);
    }

    public List<ScriptPackage> children() {
        return children;
    }

    public void start(ScriptThreadGroup parentGroup) {
        start(parentGroup, null);
    }

    @FunctionalInterface
    public interface EngineSetup {
        void install(ScriptThread thread, ScriptEngine engine) throws ScriptException;
    }

    @FunctionalInterface
    public interface GameEngineSetup {
        @Nullable Runnable install(ResolvedPackage owner, ScriptThread thread, ScriptEngine engine) throws ScriptException;
    }

    public void start(ScriptThreadGroup parentGroup, @Nullable EngineSetup setup) {
        startInternal(parentGroup, null, null, setup);
    }

    public CompletableFuture<Void> startInGame(ScriptThreadGroup parentGroup, LogicalSide side,
                                               Function<ResolvedPackage, PackageRegistry> packages, GameEngineSetup setup) {
        return startInGame(parentGroup, side, packages, owner -> !owner.info().entry().register().isEmpty(), setup);
    }

    public CompletableFuture<Void> startInGame(ScriptThreadGroup parentGroup, LogicalSide side,
                                               Function<ResolvedPackage, PackageRegistry> packages,
                                               Predicate<ResolvedPackage> contentOwner, GameEngineSetup setup) {
        if (side != LogicalSide.SERVER && side != LogicalSide.CLIENT) {
            throw new IllegalArgumentException("Game scripts require a client or server side");
        }
        List<CompletableFuture<Void>> contentEntries = new ArrayList<>();
        startInternal(parentGroup, null, new GameStart(side, packages, contentOwner, setup, contentEntries), null);
        return CompletableFuture.allOf(contentEntries.toArray(CompletableFuture[]::new));
    }

    /** Opt-in logical-side startup. Legacy start() retains its physical-side contract. */
    public void startManaged(ScriptThreadGroup parentGroup, ScriptBlockRegistry registry,
                             Function<ScriptPackage, ResourceUri> identities, LogicalSide side, boolean explicitlyTrusted) {
        if (side == LogicalSide.BOTH) throw new IllegalArgumentException("Concrete logical script side required");
        startInternal(parentGroup, new ManagedStart(registry, identities, side, explicitlyTrusted), null, null);
    }

    private record ManagedStart(ScriptBlockRegistry registry, Function<ScriptPackage, ResourceUri> identities,
                                LogicalSide side, boolean trusted) {}

    private record GameStart(LogicalSide side, Function<ResolvedPackage, PackageRegistry> packages,
                             Predicate<ResolvedPackage> contentOwner, GameEngineSetup setup,
                             List<CompletableFuture<Void>> contentEntries) {}

    private void startInternal(ScriptThreadGroup parentGroup, @Nullable ManagedStart managed,
                               @Nullable GameStart game, @Nullable EngineSetup setup) {
        if (!isRunnable()) {
            for (ScriptPackage child : children) {
                if (!child.isRunnable()) continue;
                child.startInternal(parentGroup, managed, game, setup);
            }
            return;
        }
        String groupName = resolved.info().name() != null
                ? resolved.info().name()
                : "anonymous-" + resolved.packRelativeRoot();
        LOGGER.info("[ScriptPackage] Starting package '{}'", groupName);
        this.threadGroup = parentGroup.createChild(groupName);

        ScriptConsole console = console(groupName);
        ScriptEngine engineInstance;
        try {
            if (managed != null) engineInstance = resolved.engine().create(console, managed.registry().modulePackages());
            else if (game != null) engineInstance = resolved.engine().createForGame(console, game.packages().apply(resolved));
            else engineInstance = resolved.engine().create(console);
        } catch (ScriptException e) {
            LOGGER.error("Failed to create engine for package '{}'", groupName, e);
            if (managed != null) throw new IllegalStateException("Script engine preparation failed", e);
            return;
        }
        ScriptThread thread;
        try { thread = threadGroup.createThread(groupName, engineInstance); }
        catch (RuntimeException failure) {
            try { engineInstance.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        ScriptBlockRegistry.PackageSession session;
        try {
            session = managed == null ? null : managed.registry().attach(this, thread, engineInstance,
                    managed.identities().apply(this), managed.trusted(), 1024);
        } catch (RuntimeException failure) { thread.shutdown(); throw failure; }
        AtomicBoolean failed = new AtomicBoolean();
        if (setup != null) thread.recordCall(() -> {
            try {
                setup.install(thread, engineInstance);
            } catch (ScriptException | RuntimeException error) {
                failed.set(true);
                LOGGER.error("Failed to install script APIs for package '{}'", groupName, error);
            }
        });
        if (session != null) thread.recordCall(() -> {
            try { session.install(); } catch (RuntimeException error) { failed.set(true); session.failPreparation(error); }
        });

        LogicalSide side = managed != null ? managed.side() : game != null ? game.side()
                : FMLEnvironment.dist == Dist.DEDICATED_SERVER ? LogicalSide.SERVER : LogicalSide.CLIENT;
        List<String> entriesToRun = new ArrayList<>(resolved.info().entry().common());
        if (side == LogicalSide.SERVER) entriesToRun.addAll(resolved.info().entry().server());
        if (side == LogicalSide.CLIENT) entriesToRun.addAll(resolved.info().entry().client());
        if (game != null) {
            if (!game.contentOwner().test(resolved)) {
                thread.recordCall(() -> startGameEntries(game, thread, engineInstance, entriesToRun));
            } else {
                CompletableFuture<Void> started = new CompletableFuture<>();
                game.contentEntries().add(started);
                thread.onTermination(() -> started.complete(null));
                thread.recordCall(() -> {
                    try { startGameEntries(game, thread, engineInstance, entriesToRun); }
                    finally { started.complete(null); }
                });
            }
        } else {
            for (String entry : entriesToRun) {
                LOGGER.info("[ScriptPackage] Scheduling entry '{}' for package '{}'", entry, groupName);
                thread.recordCall(() -> {
                    if (failed.get()) return;
                    if (!executeEntry(engineInstance, entry) && session != null) {
                        failed.set(true);
                        session.failPreparation(new IllegalStateException("Script entry failed: " + entry));
                    }
                });
            }
        }
        if (session != null) thread.recordCall(() -> { if (!failed.get()) session.markReady(); });

        for (ScriptPackage child : children) {
            if (!child.isRunnable()) continue;
            child.startInternal(threadGroup, managed, game, setup);
        }
    }

    private void startGameEntries(GameStart game, ScriptThread thread, ScriptEngine engine, List<String> entries) {
        try {
            Runnable activate = game.setup().install(resolved, thread, engine);
            for (String entry : entries) {
                if (!executeEntry(engine, entry) && activate != null) {
                    thread.shutdown();
                    return;
                }
            }
            if (activate != null) activate.run();
        } catch (ScriptException | RuntimeException error) {
            LOGGER.error("Failed to start game script package '{}'", resolved.info().name(), error);
            thread.shutdown();
        }
    }

    private boolean executeEntry(ScriptEngine engine, String entryName) {
        try {
            LOGGER.info("[ScriptPackage] Executing entry '{}' in package '{}'", entryName, resolved.info().name());
            executeEntry(resolved, engine, entryName);
            LOGGER.info("[ScriptPackage] Entry '{}' executed successfully in package '{}'", entryName, resolved.info().name());
            return true;
        } catch (Exception e) {
            LOGGER.error("Failed to execute entry '{}' in package '{}'", entryName, resolved.info().name(), e);
            return false;
        }
    }

    public static void registerContent(ResolvedPackage owner, PackageRegistry packages, ScriptGameRegistry registry)
            throws IOException, ScriptException {
        ScriptEngine engine = owner.engine().createForGame(console(owner.info().name()), packages);
        try {
            engine.registerGlobal("GameRegistry", registry);
            for (String entry : owner.info().entry().register()) executeEntry(owner, engine, entry);
        } finally {
            engine.close();
        }
    }

    private static ScriptConsole console(String name) {
        return new ScriptConsole() {
            @Override public void log(String message) { LOGGER.info("[{}] {}", name, message); }
            @Override public void warn(String message) { LOGGER.warn("[{}] {}", name, message); }
            @Override public void debug(String message) { LOGGER.debug("[{}] {}", name, message); }
            @Override public void info(String message) { LOGGER.info("[{}] {}", name, message); }
            @Override public void error(String message) { LOGGER.error("[{}] {}", name, message); }
        };
    }

    private static void executeEntry(ResolvedPackage owner, ScriptEngine engine, String entryName)
            throws IOException, ScriptException {
        ResolvedScript script = owner.engine().resolver.locateScript(owner, List.of(entryName));
        if (script == null) throw new IllegalArgumentException("Missing script entry: " + entryName);
        try (InputStream input = script.open()) {
            engine.executeEntry(entryName, input, owner);
        }
    }
}
