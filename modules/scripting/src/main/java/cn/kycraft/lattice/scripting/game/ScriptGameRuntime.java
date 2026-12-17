package cn.kycraft.lattice.scripting.game;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.content.device.GlobalDeviceManager;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.config.ModConfig;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dispatch and world access for one active script reload generation on one logical side.
 *
 * <p>Package APIs are attached to this owner and retired together. Game callbacks are posted to
 * package script threads, while world changes and live Minecraft access stay on the host thread.
 */
public final class ScriptGameRuntime implements AutoCloseable {
    private final MinecraftServer server;
    private final @Nullable ScriptContentRegistration content;
    private final java.util.function.IntSupplier serverStartedTick;
    private final Map<String, ScriptGame> packages = new ConcurrentHashMap<>();
    private final Map<String, ScriptCommands.Registration> commands = new ConcurrentHashMap<>();
    private final ArrayDeque<Runnable> worldChanges = new ArrayDeque<>();
    final ScriptForms.PendingForms pendingForms = new ScriptForms.PendingForms();
    // Simulation binding is owned by the logical server thread across script packages.
    final Map<UUID, ScriptRigidBody> drivenEntities = new LinkedHashMap<>();
    final ScriptNavigation navigation = new ScriptNavigation();
    private volatile boolean active = true;
    private volatile boolean stopping;
    private volatile boolean contentReady;
    private long hostTick;

    /** Creates a runtime for a client when {@code server} is {@code null}, otherwise for that server. */
    public ScriptGameRuntime(@Nullable MinecraftServer server) { this(server, null); }

    /** Creates a runtime with optional content registration for a server or client side. */
    public ScriptGameRuntime(@Nullable MinecraftServer server, @Nullable ScriptContentRegistration content) {
        this(server, content, () -> -1);
    }

    /** Creates a runtime with an explicit source for the server-started tick. */
    public ScriptGameRuntime(@Nullable MinecraftServer server, @Nullable ScriptContentRegistration content,
                             java.util.function.IntSupplier serverStartedTick) {
        this.server = server;
        this.content = content;
        this.serverStartedTick = serverStartedTick;
    }

    /** Attaches a non-content-owning package to this reload generation. */
    public ScriptGame attach(String packageName, ScriptThread thread, ScriptEngine engine) {
        return attach(packageName, thread, engine, false);
    }

    /** Attaches a package and optionally grants it ownership of content registration. */
    public ScriptGame attach(String packageName, ScriptThread thread, ScriptEngine engine, boolean contentOwner) {
        return attach(packageName, thread, engine, contentOwner, null);
    }

    /**
     * Attaches a package with its resolved source and content-ownership policy.
     *
     * @throws IllegalStateException if this runtime has started retiring
     * @throws IllegalArgumentException if the package name is already attached
     */
    public ScriptGame attach(String packageName, ScriptThread thread, ScriptEngine engine, boolean contentOwner,
                             @Nullable ResolvedPackage source) {
        if (!active || stopping) throw new IllegalStateException("Game script runtime has retired");
        ScriptGame game = new ScriptGame(this, packageName, thread, engine, contentOwner, source);
        if (packages.putIfAbsent(packageName, game) != null) {
            throw new IllegalArgumentException("Duplicate game script package: " + packageName);
        }
        if (!active || stopping) {
            detach(game);
            throw new IllegalStateException("Game script runtime has retired");
        }
        return game;
    }

    void detach(ScriptGame game) {
        if (packages.remove(game.packageName, game) && !stopping) executeHost(() -> cleanHost(game));
    }

    private void cleanHost(ScriptGame game) {
        navigation.retire(game);
        if (server != null) pendingForms.retire(server, game);
        game.hostResources.close();
    }

    /** Begins shutdown and returns a future completed after the terminal lifecycle callbacks finish. */
    public CompletableFuture<Void> beginStop() {
        stopping = true;
        worldChanges.clear();
        for (ScriptGame game : packages.values()) cleanHost(game);
        return lifecycle("server.stopping");
    }

    /**
     * Dispatches a terminal lifecycle event to all attached packages.
     *
     * @param event lifecycle event name
     * @return a future completed when all package callbacks complete
     */
    public CompletableFuture<Void> lifecycle(String event) {
        Map<String, Object> snapshot = Map.of("event", event, "tick", server().getTickCount());
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (ScriptGame game : packages.values()) pending.add(game.events().terminal(event, snapshot));
        return CompletableFuture.allOf(pending.toArray(CompletableFuture<?>[]::new));
    }

    void worldReady(ScriptGame game) {
        String event = "world.ready";
        if (server == null || !(game.events().listens(event) || game.events().listens("server.started"))) return;
        execute(() -> {
            if (game.events().listens(event)) {
                game.events().dispatch(event, null, Map.of("event", event, "worlds", ScriptWorlds.snapshots(server)));
            }
            notifyServerStarted(game);
        });
    }

    /** Notifies ready packages that the server startup phase has completed. */
    public void serverStarted() {
        for (ScriptGame game : packages.values()) notifyServerStarted(game);
    }

    private void notifyServerStarted(ScriptGame game) {
        String event = "server.started";
        int tick = serverStartedTick.getAsInt();
        if (tick < 0 || !game.isReady() || game.serverStartDelivered || !game.events().listens(event)) return;
        game.serverStartDelivered = true;
        game.events().dispatch(event, null, Map.of("event", event, "tick", tick));
    }

    boolean isServer() { return server != null; }
    boolean isActive() { return active; }
    long hostTick() { return hostTick; }

    GlobalDeviceManager deviceManager() {
        server();
        return Lattice.getBean(GlobalDeviceManager.class);
    }

    @Nullable ScriptMenuDefinition menu(ResourceLocation id) {
        return content == null ? null : content.menu(id);
    }

    ScriptNativeConfig configuration(String namespace, ModConfig.Type type) {
        ScriptNativeConfig config = content == null ? null : content.configuration(namespace, type);
        if (config == null) throw new IllegalArgumentException("No NeoForge config declared for " + namespace + " in " + type);
        return config;
    }

    Registry<ScriptRegistryEntry.Value> scriptRegistry(ResourceLocation id) {
        server();
        Registry<ScriptRegistryEntry.Value> registry = content == null ? null : content.nativeRegistry(id);
        if (registry == null) throw new IllegalArgumentException("Unknown script registry: " + id);
        return registry;
    }

    @Nullable ScriptCreateProvider createProvider() {
        return Lattice.getContext().findBean(ScriptCreateProvider.class).orElse(null);
    }

    MinecraftServer server() {
        if (server == null) throw new IllegalStateException("This operation requires a server script");
        return server;
    }

    void execute(Runnable action) {
        if (!active || stopping) throw new IllegalStateException("Game script runtime is unavailable");
        executeHost(() -> {
            if (active && !stopping) action.run();
        });
    }

    private void executeHost(Runnable action) {
        if (server != null) server.execute(action);
        else ScriptGameClient.execute(action);
    }

    void requireClient() {
        if (server != null) throw new IllegalStateException("This operation requires a client script");
    }

    ServerLevel level(ResourceLocation dimension) {
        ServerLevel level = server().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level == null) throw new IllegalArgumentException("Unknown dimension: " + dimension);
        return level;
    }

    void deferWorldChange(Runnable change) {
        worldChanges.addLast(change);
    }

    /** Applies queued world changes after the server's package callbacks for this tick. */
    public void finishServerTick() {
        if (!active || stopping || worldChanges.isEmpty()) return;
        worldChanges.removeFirst().run();
    }

    void worldRetired(ServerLevel level) {
        navigation.unload(level);
        for (ScriptGame game : packages.values()) game.hostResources.closeIn(level);
    }

    ServerPlayer player(UUID id) {
        ServerPlayer player = server().getPlayerList().getPlayer(id);
        if (player == null) throw new IllegalArgumentException("Player is offline: " + id);
        return player;
    }

    static void requireLoaded(ServerLevel level, BlockPos position) {
        if (!level.isInWorldBounds(position) || !level.hasChunkAt(position)) {
            throw new IllegalStateException("Position is outside the loaded world: " + position.toShortString());
        }
    }

    boolean listens(String event) {
        if (!active) return false;
        for (ScriptGame game : packages.values()) if (game.events().listens(event)) return true;
        return false;
    }

    boolean listens(String event, String id) {
        if (!active) return false;
        for (ScriptGame game : packages.values()) if (game.events().listens(event, id)) return true;
        return false;
    }

    /** Dispatches a client-host event to active packages. */
    public void clientEvent(String event, Map<String, Object> fields) {
        if (server != null || !listens(event)) return;
        Map<String, Object> snapshot = new LinkedHashMap<>(fields);
        snapshot.put("event", event);
        emit(event, null, snapshot);
    }

    boolean emit(String event, @Nullable String id, Map<String, Object> snapshot) {
        if (!active) return false;
        boolean intercept = false;
        for (ScriptGame game : packages.values()) intercept |= game.events().dispatch(event, id, snapshot);
        return intercept;
    }

    int adjustDrops(ServerLevel level, boolean block, ResourceLocation id, Vec3 origin, Collection<ItemEntity> drops, int experience) {
        if (!active) return experience;
        List<ScriptDropRule> matched = new ArrayList<>();
        packages.values().stream().filter(game -> game.isReady() && game.gameplay().hasDropRules())
                .sorted(Comparator.comparing(game -> game.packageName))
                .forEach(game -> game.gameplay().matchingDrops(level, block, id, matched));
        matched.sort(Comparator.comparingInt(ScriptDropRule::priority));
        for (ScriptDropRule rule : matched) {
            rule.apply(level, origin, drops);
            if (rule.experience() != null) experience = rule.experience();
        }
        return experience;
    }
    void activateContent() { contentReady = true; }

    boolean ownsContent(ScriptContentKind kind, ResourceLocation id) {
        return content != null && content.owns(kind, id);
    }

    @Nullable ScriptCommandDefinition declaredCommand(ResourceLocation id) {
        return content == null ? null : content.command(id);
    }

    private @Nullable ScriptGame contentOwner(ScriptContentKind kind, ResourceLocation id) {
        if (!active || !contentReady) return null;
        ScriptGame game = packages.get(id.getNamespace());
        return game != null && game.contentOwner && ownsContent(kind, id) ? game : null;
    }

    boolean listensContent(ScriptContentKind kind, ResourceLocation id, String hook) {
        ScriptGame game = contentOwner(kind, id);
        return game != null && game.events().listens(kind.event(hook), id.toString());
    }

    void dispatchContent(ScriptContentKind kind, ResourceLocation id, String hook, Map<String, Object> snapshot) {
        ScriptGame game = contentOwner(kind, id);
        if (game != null) {
            game.events().dispatch(kind.event(hook), id.toString(), snapshot,
                    data -> contentPayload(game, kind, id, hook, (Map<?, ?>) data));
        }
    }

    private static Map<String, Object> contentPayload(ScriptGame game, ScriptContentKind kind, ResourceLocation id,
                                                      String hook, Map<?, ?> snapshot) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hook", hook);
        data.put("snapshot", snapshot);
        switch (kind) {
            case BLOCK -> {
                ScriptBlock block = game.blocks().at((String) snapshot.get("dimension"),
                        (Integer) snapshot.get("x"), (Integer) snapshot.get("y"), (Integer) snapshot.get("z"));
                data.put("block", block);
                if (hook.startsWith("inventory_")) data.put("inventory", block.inventory());
            }
            case ENTITY -> data.put("entity", game.entities().get((String) snapshot.get("dimension"), (String) snapshot.get("entity")));
            case ITEM -> {
                data.put("item", game.items().type(id.toString()));
                ScriptItemSlot slot = snapshot.get("slotIndex") instanceof Integer index
                        ? game.items().slot((String) snapshot.get("player"), index) : null;
                data.put("slot", slot);
            }
            case EFFECT -> {
                data.put("effect", game.effects().type(id.toString()));
                data.put("entity", game.entities().get((String) snapshot.get("dimension"), (String) snapshot.get("entity")));
            }
            case DEVICE -> data.put("device", game.devices().get((String) snapshot.get("id")));
            default -> throw new IllegalArgumentException("Content kind has no behavior hooks: " + kind);
        }
        return data;
    }

    void receive(String packageName, String channel, String encoded, @Nullable UUID player) {
        ScriptGame game = packages.get(packageName);
        if (game == null || !game.events().listens(ScriptNetwork.event(channel))) return;
        Object value = GameData.decode(encoded);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("channel", channel);
        message.put("data", value);
        if (player != null) message.put("player", player.toString());
        game.events().dispatch(ScriptNetwork.event(channel), null, message);
    }

    void receiveRpc(ScriptGamePackets.Rpc packet, ScriptNetwork.Peer peer) {
        if (!active) return;
        ScriptGame game = packages.get(packet.packageName());
        if (game != null && game.isReady()) {
            game.network().receive(packet, peer);
        } else if (packet.kind() == ScriptGamePackets.RpcKind.REQUEST) {
            ScriptNetwork.failRequest(this, peer, packet, "Script package is unavailable");
        }
    }

    /** Clears pending per-player state after that player's network connection closes. */
    public void networkDisconnected(@Nullable UUID player) {
        if (!active) return;
        for (ScriptGame game : packages.values()) game.network().disconnected(player);
    }

    boolean registerCommand(String name, ScriptCommands.Registration command) {
        return active && commands.putIfAbsent(name, command) == null;
    }

    void unregisterCommand(String name, ScriptCommands.Registration command) {
        commands.remove(name, command);
    }

    ScriptCommands.Registration command(String name) {
        ScriptCommands.Registration command = active ? commands.get(name) : null;
        return command != null && command.owner().isReady() ? command : null;
    }

    void suggestCommands(CommandSourceStack source, SuggestionsBuilder builder) {
        if (!active) return;
        for (Map.Entry<String, ScriptCommands.Registration> entry : commands.entrySet()) {
            String name = entry.getKey();
            ScriptCommands.Registration command = entry.getValue();
            if (!command.nativeCommand() && command.owner().isReady() && name.startsWith(builder.getRemainingLowerCase())
                    && source.hasPermission(command.permission())) {
                builder.suggest(name);
            }
        }
    }

    /** Advances package timers and callback queues for the current host tick. */
    public void tick() {
        if (!active) return;
        ++hostTick;
        for (ScriptGame game : packages.values()) {
            game.hostResources.prune();
            if (game.isReady()) {
                game.tasks().tick(hostTick);
                game.network().tick(hostTick);
            }
        }
        if (server != null) {
            navigation.tick(hostTick);
            int tick = server.getTickCount();
            pendingForms.expire(server, tick);
            for (ScriptGame game : packages.values()) game.commands().expireReplies(tick);
            if (listens("server.tick")) emit("server.tick", null, Map.of("event", "server.tick", "tick", tick));
        } else if (listens("client.tick")) {
            emit("client.tick", null, Map.of("event", "client.tick"));
        }
    }

    /**
     * Retires all packages and releases host-side state owned by this generation.
     *
     * <p>After closing, this runtime no longer accepts callbacks or advances package state.
     */
    @Override public void close() {
        active = false;
        for (ScriptGame game : packages.values()) detach(game);
        commands.clear();
        if (server != null && !stopping) pendingForms.retire(server);
    }
}
