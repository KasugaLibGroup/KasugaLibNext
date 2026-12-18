package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static cn.kycraft.lattice.scripting.game.ScriptGamePackets.Rpc;
import static cn.kycraft.lattice.scripting.game.ScriptGamePackets.RpcKind;

/** Provides package messaging between logical sides and connected players. */
public final class ScriptNetwork implements ReusableScriptHandle {
    static final int MAX_PAYLOAD = 8192;
    private static final int MAX_PENDING = 64;
    private static final int MAX_INBOUND_PER_PEER = 16;
    private static final int TIMEOUT = 200;
    private final ScriptGame game;
    private final Map<UUID, Pending> outbound = new ConcurrentHashMap<>();
    private final Map<UUID, Incoming> inbound = new ConcurrentHashMap<>();

    ScriptNetwork(ScriptGame game) { this.game = game; }

    @Api
    public int on(String channel, ScriptFunction callback) throws ScriptException {
        return game.events().register(event(GameData.name(channel)), null, false, callback);
    }

    @Api
    public int handle(String channel, ScriptFunction callback) throws ScriptException {
        return game.events().register(requestEvent(GameData.name(channel)), null, true, callback);
    }

    @Api
    public void sendToPlayer(String player, String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        ScriptGamePackets.Message packet = message(channel, data);
        game.call(callback, () -> {
            ServerPlayer target = game.runtime.player(id);
            return ScriptGamePackets.send(target, packet);
        });
    }

    @Api
    public void sendToServer(String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        if (game.runtime.isServer()) throw new IllegalStateException("This operation requires a client script");
        ScriptGamePackets.Message packet = message(channel, data);
        game.call(callback, () -> ScriptGameClient.send(packet));
    }

    @Api
    public void broadcast(String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        ScriptGamePackets.Message packet = message(channel, data);
        game.call(callback, () -> {
            int sent = 0;
            for (ServerPlayer player : game.runtime.server().getPlayerList().getPlayers()) {
                if (ScriptGamePackets.send(player, packet)) sent++;
            }
            return sent;
        });
    }

    @Api
    public void capabilities(String player, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        game.call(callback, () -> {
            ServerPlayer target = game.runtime.player(id);
            return ScriptGamePackets.capabilities(channel -> NetworkRegistry.hasChannel(target.connection, channel));
        });
    }

    @Api
    public void capabilities(ScriptFunction callback) throws ScriptException {
        game.runtime.requireClient();
        game.call(callback, () -> ScriptGamePackets.capabilities(ScriptGameClient::hasChannel));
    }

    @Api
    public void requestToPlayer(String player, String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        request(UUID.fromString(player), channel, data, callback);
    }

    @Api
    public void requestToServer(String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        game.runtime.requireClient();
        request(null, channel, data, callback);
    }

    private void request(@Nullable UUID player, String channel, ScriptValue data, ScriptFunction callback) throws ScriptException {
        String name = GameData.name(channel);
        String body = GameData.encode(data, MAX_PAYLOAD);
        game.schedule(callback, completion -> {
            if (outbound.size() >= MAX_PENDING) throw new IllegalStateException("Too many pending script requests");
            Connection connection = player == null ? ScriptGameClient.connection() : game.runtime.player(player).connection.getConnection();
            if (connection == null) throw new IllegalStateException("No active server connection");
            UUID id = UUID.randomUUID();
            Peer peer = new Peer(player, connection);
            Pending pending = new Pending(peer, name, game.runtime.hostTick() + TIMEOUT, completion);
            outbound.put(id, pending);
            try {
                if (send(game.runtime, peer, new Rpc(game.packageName, name, id, RpcKind.REQUEST, body))) return;
                throw new IllegalStateException("The peer has no script request channel");
            } catch (RuntimeException error) {
                outbound.remove(id, pending);
                throw error;
            }
        });
    }

    @Api
    public void respond(String token, ScriptValue data, ScriptFunction callback) throws ScriptException {
        reply(UUID.fromString(token), RpcKind.SUCCESS, GameData.encode(data, MAX_PAYLOAD), callback);
    }

    @Api
    public void reject(String token, String error, ScriptFunction callback) throws ScriptException {
        if (error.isBlank() || error.length() > 512) throw new IllegalArgumentException("Expected a 1–512 character request error");
        reply(UUID.fromString(token), RpcKind.FAILURE, error, callback);
    }

    private void reply(UUID token, RpcKind kind, String body, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Incoming request = inbound.remove(token);
            return request != null && request.deadline() > game.runtime.hostTick()
                    && send(game.runtime, request.peer(), new Rpc(game.packageName, request.channel(), request.id(), kind, body));
        });
    }

    void receive(Rpc packet, Peer peer) {
        if (packet.kind() == RpcKind.REQUEST) {
            receiveRequest(packet, peer);
            return;
        }
        Pending request = outbound.get(packet.id());
        if (request == null || !request.peer().equals(peer) || !request.channel().equals(packet.channel())) return;
        if (packet.kind() == RpcKind.FAILURE) {
            if (packet.body().isBlank() || packet.body().length() > 512) return;
            if (outbound.remove(packet.id(), request)) request.callback().complete(null, packet.body());
        } else {
            Object result = GameData.decode(packet.body());
            if (outbound.remove(packet.id(), request)) request.callback().complete(result, null);
        }
    }

    private void receiveRequest(Rpc packet, Peer peer) {
        String event = requestEvent(packet.channel());
        if (!game.events().listens(event)) {
            failRequest(game.runtime, peer, packet, "No handler for script request");
            return;
        }
        if (inbound.size() >= MAX_PENDING || inbound.values().stream().filter(entry -> entry.peer().equals(peer))
                .limit(MAX_INBOUND_PER_PEER).count() >= MAX_INBOUND_PER_PEER) {
            failRequest(game.runtime, peer, packet, "Script request handler is busy");
            return;
        }
        for (Incoming other : inbound.values()) {
            if (other.peer().equals(peer) && other.id().equals(packet.id())) return;
        }
        Object data = GameData.decode(packet.body());
        UUID token = UUID.randomUUID();
        Incoming incoming = new Incoming(peer, packet.id(), packet.channel(), game.runtime.hostTick() + TIMEOUT);
        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("channel", packet.channel());
        eventData.put("token", token.toString());
        eventData.put("data", data);
        if (peer.player() != null) eventData.put("player", peer.player().toString());
        inbound.put(token, incoming);
        if (!game.events().dispatch(event, null, eventData) && inbound.remove(token, incoming)) {
            failRequest(game.runtime, peer, packet, "Script request handler is unavailable");
        }
    }

    static void failRequest(ScriptGameRuntime runtime, Peer peer, Rpc packet, String failure) {
        send(runtime, peer, new Rpc(packet.packageName(), packet.channel(), packet.id(), RpcKind.FAILURE, failure));
    }

    private static boolean send(ScriptGameRuntime runtime, Peer peer, Rpc packet) {
        if (peer.player() == null) return peer.connection() == ScriptGameClient.connection() && ScriptGameClient.send(packet);
        ServerPlayer player = runtime.server().getPlayerList().getPlayer(peer.player());
        return player != null && player.connection.getConnection() == peer.connection() && ScriptGamePackets.send(player, packet);
    }

    void tick(long tick) {
        for (Map.Entry<UUID, Pending> entry : outbound.entrySet()) {
            Pending request = entry.getValue();
            if (request.deadline() <= tick && outbound.remove(entry.getKey(), request)) {
                request.callback().complete(null, "Script request timed out");
            }
        }
        inbound.values().removeIf(request -> request.deadline() <= tick);
    }

    void disconnected(@Nullable UUID player) {
        for (Map.Entry<UUID, Pending> entry : outbound.entrySet()) {
            Pending request = entry.getValue();
            if (Objects.equals(request.peer().player(), player) && outbound.remove(entry.getKey(), request)) {
                request.callback().complete(null, "Script request peer disconnected");
            }
        }
        inbound.values().removeIf(request -> Objects.equals(request.peer().player(), player));
    }

    void close() {
        outbound.clear();
        inbound.clear();
    }

    private ScriptGamePackets.Message message(String channel, ScriptValue data) throws ScriptException {
        return new ScriptGamePackets.Message(game.packageName, GameData.name(channel), GameData.encode(data, MAX_PAYLOAD));
    }

    static String event(String channel) { return "message:" + channel; }
    private static String requestEvent(String channel) { return "request:" + channel; }

    record Peer(@Nullable UUID player, Connection connection) {}
    private record Pending(Peer peer, String channel, long deadline, ScriptGame.Callback callback) {}
    private record Incoming(Peer peer, UUID id, String channel, long deadline) {}
}
