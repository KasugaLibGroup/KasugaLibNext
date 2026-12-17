package cn.kycraft.lattice.scripting.game;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.core.resource.script.ScriptContract;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.resource.ScriptSubmissionRing;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptReference;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One script package's game API and callback owner.
 *
 * <p>Each package receives its own facades and completion queue. Script callbacks run on the
 * package's {@link ScriptThread}; operations that touch live Minecraft objects are dispatched to
 * the owning host thread. Closing the package retires its callbacks and resources.
 */
public final class ScriptGame implements ReusableScriptHandle {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_CALLBACKS = 512;
    private static final ScriptContract COMPLETION = new ScriptContract(List.of(), ScriptContract.Type.VOID);

    final ScriptGameRuntime runtime;
    final String packageName;
    final boolean contentOwner;
    final ScriptHostResources hostResources = new ScriptHostResources();
    private final ScriptThread thread;
    private final ScriptEngine engine;
    private final Set<Callback> callbacks = new HashSet<>();
    private final List<Runnable> startupActions = new ArrayList<>();
    private final ScriptSubmissionRing completions;
    private final ScriptBlocks blocks;
    private final ScriptFluids fluids;
    private final ScriptWorlds worlds;
    private final ScriptEntities entities;
    private final ScriptEffects effects;
    private final ScriptItems items;
    private final ScriptMenus menus;
    private final ScriptEvents events;
    private final ScriptCommands commands;
    private final ScriptWorldData data;
    private final ScriptNetwork network;
    private final ScriptForms forms;
    private final ScriptAudio audio;
    private final ScriptScenes scenes;
    private final ScriptPhysics physics;
    private final ScriptCameras cameras;
    private final ScriptRendering rendering;
    private final ScriptUi ui;
    private final ScriptResources resources;
    private final ScriptHost host;
    private final ScriptTasks tasks;
    private final ScriptGameplayData gameplay;
    private final ScriptStructures structures;
    private final ScriptDevices devices;
    private final ScriptCreate create;
    private volatile boolean closed;
    private volatile boolean ready;
    // Written only on the server thread.
    boolean serverStartDelivered;

    ScriptGame(ScriptGameRuntime runtime, String packageName, ScriptThread thread, ScriptEngine engine,
               boolean contentOwner, @Nullable ResolvedPackage source) {
        this.runtime = runtime;
        this.packageName = packageName;
        this.contentOwner = contentOwner;
        this.thread = thread;
        this.engine = engine;
        blocks = new ScriptBlocks(this);
        fluids = new ScriptFluids(this);
        worlds = new ScriptWorlds(this);
        entities = new ScriptEntities(this);
        effects = new ScriptEffects(this);
        items = new ScriptItems(this);
        menus = new ScriptMenus(this);
        events = new ScriptEvents(this, thread.createSubmissionRing(packageName, 0, 256));
        completions = thread.createSubmissionRing(packageName, 0, MAX_CALLBACKS);
        commands = new ScriptCommands(this);
        data = new ScriptWorldData(this);
        network = new ScriptNetwork(this);
        forms = new ScriptForms(this);
        audio = new ScriptAudio(this);
        scenes = new ScriptScenes(this);
        physics = new ScriptPhysics(this);
        cameras = new ScriptCameras(this);
        rendering = new ScriptRendering(this);
        ui = new ScriptUi(this);
        resources = new ScriptResources(this, source, thread, engine);
        host = new ScriptHost(this, source);
        tasks = new ScriptTasks(this);
        gameplay = new ScriptGameplayData(this);
        structures = new ScriptStructures(this);
        devices = new ScriptDevices(this);
        create = new ScriptCreate(this);
        thread.onTermination(this::close);
    }

    /** Returns {@code "server"} or {@code "client"} for this runtime. */
    @Api public String side() { return runtime.isServer() ? "server" : "client"; }
    /** Returns the block content and world-block facade. */
    @Api public ScriptBlocks blocks() { return blocks; }
    /** Returns the fluid lookup and interaction facade. */
    @Api public ScriptFluids fluids() { return fluids; }
    /** Returns dimension and world access. */
    @Api public ScriptWorlds worlds() { return worlds; }
    /** Returns entity lookup and interaction. */
    @Api public ScriptEntities entities() { return entities; }
    /** Returns status-effect access. */
    @Api public ScriptEffects effects() { return effects; }
    /** Returns item lookup, inventory, and slot access. */
    @Api public ScriptItems items() { return items; }
    /** Returns menu registration and player-menu access. */
    @Api public ScriptMenus menus() { return menus; }
    /** Returns package event registration and dispatch. */
    @Api public ScriptEvents events() { return events; }
    /** Returns command registration and command context access. */
    @Api public ScriptCommands commands() { return commands; }
    /** Returns persistent world data access. */
    @Api public ScriptWorldData data() { return data; }
    /** Returns client/server package messaging. */
    @Api public ScriptNetwork network() { return network; }
    /** Returns player forms and form-response handling. */
    @Api public ScriptForms forms() { return forms; }
    /** Returns sound playback and scene audio access. */
    @Api public ScriptAudio audio() { return audio; }
    /** Returns scene creation and scene-node access. */
    @Api public ScriptScenes scenes() { return scenes; }
    /** Returns rigid-body and physics-world access. */
    @Api public ScriptPhysics physics() { return physics; }
    /** Returns camera and viewport controls. */
    @Api public ScriptCameras cameras() { return cameras; }
    /** Returns render effects and client rendering controls. */
    @Api public ScriptRendering rendering() { return rendering; }
    /** Returns screen, HUD, and world-panel access. */
    @Api public ScriptUi ui() { return ui; }
    /** Returns package resource access and virtual-resource registration. */
    @Api public ScriptResources resources() { return resources; }
    /** Returns host metadata and host configuration access. */
    @Api public ScriptHost host() { return host; }
    /** Returns delayed and scheduled task controls. */
    @Api public ScriptTasks tasks() { return tasks; }
    /** Returns gameplay data queries and callback helpers. */
    @Api public ScriptGameplayData gameplay() { return gameplay; }
    /** Returns structure and block-pattern operations. */
    @Api public ScriptStructures structures() { return structures; }
    /** Returns device and train-device registration and access. */
    @Api public ScriptDevices devices() { return devices; }
    /** Returns optional Create integration. */
    @Api public ScriptCreate create() { return create; }

    boolean isActive() { return !closed && runtime.isActive(); }
    boolean isReady() { return ready && isActive(); }

    /** Called on the engine thread after every package entry has loaded successfully. */
    public void activate() {
        requireOwner();
        if (ready) return;
        ready = true;
        for (Runnable action : startupActions) action.run();
        startupActions.clear();
        runtime.worldReady(this);
    }

    void whenReady(Runnable action) {
        requireOwner();
        if (ready) {
            action.run();
            return;
        }
        if (startupActions.size() >= MAX_CALLBACKS) throw new IllegalStateException("Too many startup game actions");
        startupActions.add(action);
    }

    CompletableFuture<Void> queueLifecycle(Runnable action) {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        try {
            thread.recordCall(() -> {
                try {
                    action.run();
                } finally {
                    completion.complete(null);
                }
            });
        } catch (RejectedExecutionException failure) {
            completion.completeExceptionally(failure);
        }
        return completion;
    }

    boolean queueOnOwner(Runnable action) {
        try {
            thread.recordCall(action);
            return true;
        } catch (RejectedExecutionException failure) {
            return false;
        }
    }

    void requireOwner() {
        if (Thread.currentThread() != thread || !isActive()) {
            throw new IllegalStateException("Game API requires the active script package thread");
        }
    }

    int behavior(ScriptContentKind kind, String path, String hook, ScriptFunction callback) throws ScriptException {
        requireOwner();
        runtime.server();
        if (!kind.hooks.contains(hook)) throw new IllegalArgumentException("Unknown content behavior: " + kind.event(hook));
        if (!contentOwner) throw new IllegalStateException("Content behaviors require the installed content package");
        ResourceLocation id = kind.id(packageName, path);
        if (!runtime.ownsContent(kind, id)) throw new IllegalArgumentException("Unknown registered content: " + id);
        return events.register(kind.event(hook), id.toString(), false, callback);
    }

    Callback retain(ScriptFunction function) throws ScriptException {
        requireOwner();
        if (callbacks.size() >= MAX_CALLBACKS) throw new IllegalStateException("Too many active game callbacks");
        ScriptFunction pinned = function.cloneValue();
        try {
            ScriptReference.pinFor(pinned);
        } catch (ScriptException error) {
            pinned.close();
            throw error;
        }
        Callback callback = new Callback(pinned);
        callbacks.add(callback);
        return callback;
    }

    void call(ScriptFunction function, Supplier<?> action) throws ScriptException {
        schedule(function, completion -> completion.complete(action.get(), null));
    }

    void schedule(ScriptFunction function, Consumer<Callback> action) throws ScriptException {
        Callback callback = retain(function);
        try {
            whenReady(() -> execute(callback, action));
        } catch (RuntimeException error) {
            callback.close();
            throw error;
        }
    }

    private void execute(Callback callback, Consumer<Callback> action) {
        try {
            runtime.execute(() -> {
                if (!isReady()) return;
                try {
                    action.accept(callback);
                } catch (RuntimeException error) {
                    callback.fail(error);
                }
            });
        } catch (RuntimeException error) {
            callback.fail(error);
        }
    }

    private void close() {
        closed = true;
        runtime.detach(this);
        startupActions.clear();
        for (Callback callback : List.copyOf(callbacks)) callback.close();
        events.close();
        tasks.close();
        commands.close();
        network.close();
        resources.close();
    }

    final class Callback {
        private final ScriptFunction function;
        private final AtomicBoolean completed = new AtomicBoolean();
        private boolean released;
        private boolean invoking;

        private Callback(ScriptFunction function) { this.function = function; }

        void deliver(Object value) {
            if (!isReady() || released) return;
            invoking = true;
            ScriptValue argument = null;
            try {
                argument = engine.createValue(value);
                function.executeVoid(argument);
            } catch (ScriptException | RuntimeException error) {
                LOGGER.error("Game event callback failed in {}", packageName, error);
            } finally {
                releaseValue(argument);
                invoking = false;
                if (released) releaseValue(function);
            }
        }

        void complete(Object value, String error) {
            if (!isReady() || !completed.compareAndSet(false, true)) return;
            // One completion per retained callback and a separate queue from gameplay events.
            completions.submit(COMPLETION, List.of(), ignored -> {
                ScriptValue result = null;
                ScriptValue failure = null;
                try {
                    if (!isReady() || released) return null;
                    result = engine.createValue(value);
                    failure = engine.createValue(error);
                    function.executeVoid(result, failure);
                } catch (ScriptException | RuntimeException exception) {
                    LOGGER.error("Game operation callback failed in {}", packageName, exception);
                } finally {
                    releaseValue(result);
                    releaseValue(failure);
                    close();
                }
                return null;
            });
        }

        void fail(RuntimeException error) {
            complete(null, error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        }

        void close() {
            if (released) return;
            released = true;
            callbacks.remove(this);
            if (!invoking) releaseValue(function);
        }
    }

    private static void releaseValue(ScriptValue value) {
        if (value == null) return;
        try {
            value.close();
        } catch (ScriptException error) {
            LOGGER.warn("Could not release a game callback value", error);
        }
    }
}
