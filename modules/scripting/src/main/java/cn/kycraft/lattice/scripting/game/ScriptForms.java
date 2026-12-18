package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Builds player-facing forms and handles their submitted responses. */
public final class ScriptForms implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptForms(ScriptGame game) { this.game = game; }

    @Api
    public void open(String player, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        String json = GameData.object(definition).toString();
        ScriptFormDefinition spec = ScriptFormDefinition.parse(json);
        UUID request = UUID.randomUUID();
        game.schedule(callback, completion -> game.runtime.pendingForms.open(
                game.runtime.player(id), request, game, spec, json, false, completion));
    }

    @Api
    public String openLive(String player, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        UUID request = UUID.randomUUID();
        String json = GameData.object(definition).toString();
        ScriptFormDefinition spec = ScriptFormDefinition.parseLive(json);
        game.schedule(callback, completion -> game.runtime.pendingForms.open(
                game.runtime.player(id), request, game, spec, json, true, completion));
        return request.toString();
    }

    @Api
    public void update(String player, String form, int revision, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        UUID request = UUID.fromString(form);
        String json = GameData.object(definition).toString();
        ScriptFormDefinition spec = ScriptFormDefinition.parseLive(json);
        game.call(callback, () -> game.runtime.pendingForms.update(game.runtime.player(id), game, request, revision, spec, json));
    }

    @Api
    public void close(String player, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        game.call(callback, () -> game.runtime.pendingForms.close(game.runtime.player(id), game));
    }

    static final class PendingForms {
        private static final class Pending {
            private final UUID player;
            private final UUID id;
            private final ScriptGame owner;
            private final Connection connection;
            private final int started;
            private final boolean live;
            private final ScriptGame.Callback callback;
            private ScriptFormDefinition definition;
            private int revision = 1;
            private int lastInputTick;
            private int inputsThisTick;

            Pending(ServerPlayer player, UUID id, ScriptGame owner, ScriptFormDefinition definition,
                    boolean live, ScriptGame.Callback callback) {
                this.player = player.getUUID();
                this.connection = player.connection.getConnection();
                this.started = player.server.getTickCount();
                this.id = id;
                this.owner = owner;
                this.definition = definition;
                this.live = live;
                this.callback = callback;
            }

            boolean matches(ServerPlayer player) { return connection == player.connection.getConnection(); }

            boolean allowInput(int tick) {
                if (lastInputTick != tick) {
                    lastInputTick = tick;
                    inputsThisTick = 0;
                }
                if (inputsThisTick >= 4) return false;
                inputsThisTick++;
                return true;
            }

            void complete(String status) { callback.complete(Map.of("status", status), null); }
        }

        private final Map<UUID, Pending> pending = new HashMap<>();
        private boolean retired;

        synchronized void open(ServerPlayer player, UUID id, ScriptGame owner, ScriptFormDefinition definition,
                               String json, boolean live, ScriptGame.Callback callback) {
            if (retired) throw new IllegalStateException("Game script runtime has retired");
            if (live && !ScriptGamePackets.liveForms(key -> NetworkRegistry.hasChannel(player.connection, key))) {
                throw new IllegalStateException("Player does not have the live script form channels");
            }
            Pending request = new Pending(player, id, owner, definition, live, callback);
            boolean sent = live
                    ? ScriptGamePackets.send(player, new ScriptGamePackets.FormFrame(id, request.revision, json))
                    : ScriptGamePackets.send(player, new ScriptGamePackets.Form(id, json));
            if (!sent) {
                throw new IllegalStateException("Player does not have the script form channel");
            }
            Pending previous = pending.put(player.getUUID(), request);
            if (previous != null) previous.complete("superseded");
        }

        synchronized boolean update(ServerPlayer player, ScriptGame owner, UUID id, int revision,
                                    ScriptFormDefinition definition, String json) {
            Pending request = pending.get(player.getUUID());
            if (request == null || request.owner != owner || !request.live || !request.matches(player)
                    || !request.id.equals(id) || request.revision != revision || revision == Integer.MAX_VALUE) return false;
            if (!ScriptGamePackets.send(player, new ScriptGamePackets.FormFrame(id, revision + 1, json))) return false;
            request.definition = definition;
            request.revision++;
            return true;
        }

        synchronized void receive(ServerPlayer player, ScriptGamePackets.Reply reply) {
            Pending request = pending.get(player.getUUID());
            if (request == null || request.live || !request.matches(player) || !request.id.equals(reply.id())) return;
            pending.remove(request.player);
            if (reply.cancelled()) {
                request.complete("cancelled");
                return;
            }
            try {
                request.callback.complete(Map.of("status", "submitted", "values", request.definition.validate(reply.answers())), null);
            } catch (IllegalArgumentException error) {
                request.callback.complete(null, error.getMessage());
            }
        }

        synchronized void receive(ServerPlayer player, ScriptGamePackets.FormInput input) {
            Pending request = pending.get(player.getUUID());
            if (request == null || !request.live || !request.matches(player) || !request.id.equals(input.id())) return;
            if (input.kind() == ScriptGamePackets.FormInputKind.CANCEL) {
                pending.remove(request.player);
                request.complete("cancelled");
                return;
            }
            if (request.revision != input.revision()) return;
            boolean action = input.kind() == ScriptGamePackets.FormInputKind.ACTION;
            if (action ? !request.definition.allows(input.action()) : !input.action().isEmpty()) return;
            boolean submit = input.kind() == ScriptGamePackets.FormInputKind.SUBMIT;
            if (!submit && !request.allowInput(player.server.getTickCount())) return;
            Map<String, Object> values;
            try {
                values = request.definition.validate(input.values());
            } catch (IllegalArgumentException error) {
                if (submit) {
                    pending.remove(request.player);
                    dismiss(player, request);
                    request.callback.complete(null, error.getMessage());
                }
                return;
            }
            if (submit) {
                pending.remove(request.player);
                dismiss(player, request);
                request.callback.complete(Map.of("status", "submitted", "values", values), null);
                return;
            }
            request.owner.events().dispatch("form.input", null, Map.of(
                    "event", "form.input", "player", request.player.toString(), "form", request.id.toString(),
                    "revision", request.revision, "kind", action ? "action" : "change",
                    "action", input.action(), "values", values));
        }

        synchronized boolean close(ServerPlayer player, ScriptGame owner) {
            Pending request = pending.get(player.getUUID());
            if (request == null || request.owner != owner || !request.matches(player)) return false;
            pending.remove(request.player);
            dismiss(player, request);
            request.complete("cancelled");
            return true;
        }

        synchronized void disconnected(ServerPlayer player) {
            Pending request = pending.get(player.getUUID());
            if (request != null && request.matches(player)) {
                pending.remove(request.player);
                request.complete("disconnected");
            }
        }

        synchronized void expire(MinecraftServer server, int tick) {
            for (Pending request : List.copyOf(pending.values())) {
                if (tick - request.started < 1200) continue;
                pending.remove(request.player);
                dismiss(server.getPlayerList().getPlayer(request.player), request);
                request.complete("timed_out");
            }
        }

        synchronized void retire(MinecraftServer server, ScriptGame owner) {
            for (Pending request : List.copyOf(pending.values())) {
                if (request.owner != owner) continue;
                pending.remove(request.player);
                dismiss(server.getPlayerList().getPlayer(request.player), request);
            }
        }

        void retire(MinecraftServer server) {
            List<Pending> requests;
            synchronized (this) {
                retired = true;
                requests = List.copyOf(pending.values());
                pending.clear();
            }
            if (!requests.isEmpty()) server.execute(() -> {
                for (Pending request : requests) dismiss(server.getPlayerList().getPlayer(request.player), request);
            });
        }

        private static void dismiss(ServerPlayer player, Pending request) {
            if (player == null || !request.matches(player)) return;
            if (request.live) ScriptGamePackets.send(player, new ScriptGamePackets.FormFrame(request.id, request.revision, ""));
            else ScriptGamePackets.send(player, new ScriptGamePackets.Form(request.id, ""));
        }
    }
}
