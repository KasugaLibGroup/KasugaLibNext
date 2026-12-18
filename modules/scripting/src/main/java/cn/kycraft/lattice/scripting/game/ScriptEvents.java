package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.script.ScriptContract;
import cn.kycraft.lattice.core.resource.script.ScriptTicket;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.resource.ScriptSubmissionRing;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.UnaryOperator;

/** Subscriptions belong to the installing package and its logical side. */
public final class ScriptEvents implements ReusableScriptHandle {
    private static final Set<String> EVENTS = Set.of(
            "server.tick", "server.started", "server.stopping", "server.stopped", "client.tick", "client.key", "client.mouse", "client.join", "client.leave",
            "world.ready", "world.load", "world.save", "world.unload", "world.tick", "chunk.load", "chunk.unload",
            "ui.action", "ui.input", "package.config_changed",
            "create.device", "menu.open", "menu.close", "menu.stack", "menu.click", "menu.clicked", "menu.action", "menu.input", "form.input",
            "player.join", "player.leave", "player.respawn",
            "player.dimension", "player.chat", "block.use", "block.attack", "block.break", "block.place", "block.neighbor", "block.drops",
            "entity.join", "entity.leave", "entity.tick", "entity.interact", "entity.attack", "entity.damage", "entity.death",
            "entity.spawn_attempt", "entity.travel", "entity.drops", "entity.projectile_impact",
            "entity.equipment_change", "entity.mount_attempt", "entity.dismount_attempt",
            "entity.effect_apply", "entity.effect_remove", "entity.effect_expire",
            "item.use", "item.use_on", "item.interact_entity", "item.attack_entity", "item.finish", "item.pickup",
            "item.toss", "item.craft", "item.use_start", "item.use_tick", "item.use_stop", "command.before", "command.result",
            "crafting.preview");
    private static final Set<String> INTERCEPTABLE = Set.of(
            "block.use", "block.attack", "block.break", "block.place", "block.drops",
            "entity.interact", "entity.attack", "entity.join", "entity.spawn_attempt", "entity.travel", "entity.drops", "entity.projectile_impact",
            "item.use", "item.use_on", "item.interact_entity", "item.attack_entity",
            "item.use_start", "item.use_tick", "item.use_stop", "player.chat", "command.before", "menu.click", "menu.stack",
            "crafting.preview");
    private static final ScriptContract EVENT = new ScriptContract(List.of(ScriptContract.Type.OBJECT), ScriptContract.Type.VOID);

    private final ScriptGame game;
    private final ScriptSubmissionRing ring;
    private final Map<String, Map<Integer, Listener>> listeners = new ConcurrentHashMap<>();
    private final Map<Integer, String> subscriptions = new HashMap<>();
    private int serial;

    ScriptEvents(ScriptGame game, ScriptSubmissionRing ring) {
        this.game = game;
        this.ring = ring;
    }

    /**
     * Observes game events without intercepting their actions.
     *
     * @param event built-in, external, or custom event name
     * @param callback listener receiving one event payload
     * @return package subscription ID for off(int)
     */
    @Api
    public int on(String event, ScriptFunction callback) throws ScriptException {
        return register(checked(event), null, false, callback);
    }

    /**
     * Observes only events whose content ID matches.
     *
     * @param event event name
     * @param typeId content resource ID
     * @param callback listener receiving one matching payload
     * @return package subscription ID
     */
    @Api
    public int on(String event, String typeId, ScriptFunction callback) throws ScriptException {
        return register(checked(event), GameData.id(typeId).toString(), false, callback);
    }

    /**
     * Observes events matching all filter conditions; higher priorities run first.
     *
     * @param event event name
     * @param filter selection of ID, dimension, player, actor, custom scalar fields and priority
     * @param callback listener receiving one matching payload
     * @return package subscription ID
     */
    @Api
    public int listen(String event, ScriptValue filter, ScriptFunction callback) throws ScriptException {
        return subscribe(checked(event), Selection.parse(GameData.object(filter)), false, callback);
    }

    /**
     * Registers a server-side interceptor. Interception is signalled when the delivery is accepted,
     * not by the listener return value.
     *
     * @param event interceptable event name
     * @param filter selection of ID, dimension, player, actor, custom scalar fields and priority
     * @param callback listener receiving one matching payload
     * @return package subscription ID
     */
    @Api
    public int interceptMatching(String event, ScriptValue filter, ScriptFunction callback) throws ScriptException {
        return subscribe(interceptable(event), Selection.parse(GameData.object(filter)), true, callback);
    }

    /**
     * Intercepts supported server events for one content ID.
     *
     * @param event interceptable event name
     * @param typeId content resource ID
     * @param callback listener receiving one matching payload
     * @return package subscription ID
     */
    @Api
    public int intercept(String event, String typeId, ScriptFunction callback) throws ScriptException {
        return register(interceptable(event), GameData.id(typeId).toString(), true, callback);
    }

    /**
     * Installs an unfiltered chat interceptor on the server.
     *
     * @param event player.chat; other events require a typed or filtered overload
     * @param callback listener receiving one chat payload
     * @return package subscription ID
     */
    @Api
    public int intercept(String event, ScriptFunction callback) throws ScriptException {
        if (!event.equals("player.chat")) throw new IllegalArgumentException("Interception requires a content type ID");
        game.runtime.server();
        return register(event, null, true, callback);
    }

    /**
     * Removes this package's subscription and releases its listener.
     *
     * @param subscription subscription ID
     * @return whether the subscription was still registered
     */
    @Api
    public boolean off(int subscription) {
        game.requireOwner();
        String event = subscriptions.remove(subscription);
        if (event == null) return false;
        Map<Integer, Listener> group = listeners.get(event);
        Listener listener = group.remove(subscription);
        if (group.isEmpty()) listeners.remove(event);
        listener.callback().close();
        return true;
    }

    /**
     * Broadcasts a custom event after the package is ready.
     *
     * @param name event name without the custom: prefix
     * @param data script data snapshotted before dispatch
     */
    @Api
    public void emit(String name, ScriptValue data) throws ScriptException {
        game.requireOwner();
        String event = "custom:" + GameData.name(name);
        String encoded = GameData.encode(data, 16_384);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("event", event);
        snapshot.put("package", game.packageName);
        snapshot.put("data", GameData.decode(encoded));
        game.whenReady(() -> game.runtime.emit(event, null, snapshot));
    }

    private static String checked(String event) {
        if (EVENTS.contains(event)) return event;
        if (event.startsWith("custom:")) return "custom:" + GameData.name(event.substring("custom:".length()));
        String external = ScriptExternalEvents.name(event);
        if (external != null) return external;
        throw new IllegalArgumentException("Unknown game event: " + event);
    }

    private String interceptable(String event) {
        String name = checked(event);
        if (!INTERCEPTABLE.contains(name) && !ScriptExternalEvents.canIntercept(name)) {
            throw new IllegalArgumentException("Event cannot be intercepted: " + event);
        }
        game.runtime.server();
        return name;
    }

    int register(String event, @Nullable String id, boolean intercept, ScriptFunction function) throws ScriptException {
        return subscribe(event, new Selection(id, null, null, null, Map.of(), 0), intercept, function);
    }

    private int subscribe(String event, Selection selection, boolean intercept, ScriptFunction function) throws ScriptException {
        if (serial == Integer.MAX_VALUE) throw new IllegalStateException("Script event subscription IDs exhausted");
        ScriptGame.Callback callback = game.retain(function);
        int subscription = ++serial;
        listeners.computeIfAbsent(event, ignored -> new ConcurrentSkipListMap<>())
                .put(subscription, new Listener(selection, intercept, callback));
        subscriptions.put(subscription, event);
        return subscription;
    }

    boolean listens(String event) {
        return game.isReady() && listeners.containsKey(event);
    }

    boolean listens(String event, String id) {
        if (!game.isReady()) return false;
        Map<Integer, Listener> group = listeners.get(event);
        if (group == null) return false;
        for (Listener listener : group.values()) if (listener.selection().matchesId(id)) return true;
        return false;
    }

    boolean dispatch(String event, @Nullable String id, Map<String, Object> data) {
        return dispatch(event, id, data, UnaryOperator.identity());
    }

    boolean dispatch(String event, @Nullable String id, Map<String, Object> data, UnaryOperator<Object> argument) {
        List<Listener> matching = matching(event, id, data);
        if (matching.isEmpty()) return false;
        ScriptTicket ticket = ring.submit(EVENT, List.of(data), arguments -> {
            if (!game.isReady()) return null;
            Object payload = argument.apply(arguments.getFirst());
            deliver(matching, payload);
            return null;
        });
        return accepted(ticket) && matching.stream().anyMatch(Listener::intercept);
    }

    CompletableFuture<Void> terminal(String event, Map<String, Object> snapshot) {
        List<Listener> matching = matching(event, null, snapshot);
        if (matching.isEmpty()) return CompletableFuture.completedFuture(null);
        return game.queueLifecycle(() -> deliver(matching, snapshot));
    }

    private List<Listener> matching(String event, @Nullable String id, Map<String, Object> data) {
        if (!game.isReady()) return List.of();
        Map<Integer, Listener> group = listeners.get(event);
        if (group == null) return List.of();
        List<Listener> matching = new ArrayList<>();
        for (Listener listener : group.values()) {
            if (listener.selection().matches(id, data)) matching.add(listener);
        }
        matching.sort(Comparator.comparingInt((Listener listener) -> listener.selection().priority()).reversed());
        return matching;
    }

    private static void deliver(List<Listener> listeners, Object payload) {
        for (Listener listener : listeners) listener.callback().deliver(payload);
    }

    boolean enqueue(ScriptGame.Callback callback, Map<String, Object> data) {
        if (!game.isReady()) return false;
        return accepted(ring.submit(EVENT, List.of(data), arguments -> {
            callback.deliver(arguments.getFirst());
            return null;
        }));
    }

    private static boolean accepted(ScriptTicket ticket) {
        return ticket.status() != ScriptTicket.Status.REJECTED && ticket.status() != ScriptTicket.Status.CANCELLED;
    }

    void close() {
        listeners.clear();
        subscriptions.clear();
        ring.close();
    }

    private record Listener(Selection selection, boolean intercept, ScriptGame.Callback callback) {}

    private record Selection(@Nullable String id, @Nullable String dimension, @Nullable String player, @Nullable String actor,
                             Map<String, JsonElement> fields, int priority) {
        static Selection parse(JsonObject value) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(value);
            String id = options.string("id", "");
            String dimension = options.string("dimension", "");
            String player = options.string("player", "");
            String actor = options.string("actor", "");
            int priority = options.integer("priority", 0, -1000, 1000);
            JsonElement expected = value.remove("fields");
            Map<String, JsonElement> fields = new HashMap<>();
            if (expected != null) {
                if (!expected.isJsonObject() || expected.getAsJsonObject().size() > 16) {
                    throw new IllegalArgumentException("Expected at most 16 scalar filter fields");
                }
                for (Map.Entry<String, JsonElement> entry : expected.getAsJsonObject().entrySet()) {
                    if (!entry.getKey().matches("[a-zA-Z_][a-zA-Z0-9_]{0,63}")
                            || !entry.getValue().isJsonPrimitive() && !entry.getValue().isJsonNull()) {
                        throw new IllegalArgumentException("Invalid event filter field: " + entry.getKey());
                    }
                    fields.put(entry.getKey(), entry.getValue());
                }
            }
            options.finish();
            return new Selection(id.isEmpty() ? null : GameData.id(id).toString(),
                    dimension.isEmpty() ? null : GameData.id(dimension).toString(),
                    player.isEmpty() ? null : UUID.fromString(player).toString(),
                    actor.isEmpty() ? null : UUID.fromString(actor).toString(), Map.copyOf(fields), priority);
        }

        boolean matchesId(@Nullable String candidate) { return id == null || id.equals(candidate); }

        boolean matches(@Nullable String candidate, Map<String, Object> data) {
            if (!matchesId(candidate) || dimension != null && !dimension.equals(data.get("dimension"))
                    || player != null && !player.equals(data.get("player")) || actor != null && !actor.equals(data.get("actor"))) {
                return false;
            }
            for (Map.Entry<String, JsonElement> expected : fields.entrySet()) {
                if (!data.containsKey(expected.getKey())) return false;
                Object field = data.get(expected.getKey());
                JsonElement value = expected.getValue();
                if (value.isJsonNull() && field == null) continue;
                if (!value.isJsonPrimitive()) return false;
                if (value.getAsJsonPrimitive().isString() && value.getAsString().equals(field)) continue;
                if (value.getAsJsonPrimitive().isBoolean() && Boolean.valueOf(value.getAsBoolean()).equals(field)) continue;
                if (value.getAsJsonPrimitive().isNumber() && field instanceof Number number
                        && value.getAsDouble() == number.doubleValue()) continue;
                return false;
            }
            return true;
        }
    }
}
