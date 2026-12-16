package cn.kycraft.lattice.scripting;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d.NativeBox3D;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;

/** Server-thread world operations and snapshots for installed legacy script packs. */
public final class ServerGame {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> OPERATIONS = Set.of("fill", "setblock", "summon", "kill",
            "forceload", "gamemode", "give", "clear", "particle", "playsound", "title", "tellraw", "ride", "tp");
    private static final int MAX_REQUEST_LENGTH = 131_072;
    private static final int MAX_OPERATIONS = 512;

    record BlockClick(BlockPos position, int tick) {}
    private record DeviceUseTarget(ServerLevel level, Item item, String key, double distance) {}

    private final MinecraftServer server;
    private final Map<UUID, BlockClick> clicks;
    private boolean pending;
    private boolean closed;
    private String result;
    private UUID scenePlayer;
    private String sceneJson;
    private int sceneTick;
    private final Map<String, ScriptRigidBlock> rigidBlocks = new HashMap<>();
    private final Map<UUID, JsonArray> deviceUses = new HashMap<>();
    private DeviceUseTarget deviceUseTarget;
    private ServerLevel fallDamageDisabledLevel;
    private int physicsTick = -1;

    ServerGame(MinecraftServer server, Map<UUID, BlockClick> clicks) {
        this.server = server;
        this.clicks = clicks;
    }

    @Api
    public synchronized boolean submit(String requestJson) {
        if (closed || pending || result != null) return false;
        if (requestJson.length() > MAX_REQUEST_LENGTH) throw new IllegalArgumentException("Game request is too large");
        JsonObject request = JsonParser.parseString(requestJson).getAsJsonObject();
        pending = true;
        server.execute(() -> run(request));
        return true;
    }

    @Api
    public synchronized String take() {
        String response = result;
        result = null;
        return response;
    }

    private void run(JsonObject request) {
        synchronized (this) {
            if (closed) return;
        }
        JsonObject response;
        try {
            response = exchange(request);
        } catch (RuntimeException error) {
            LOGGER.error("Script world exchange failed", error);
            response = new JsonObject();
            response.addProperty("error", error.toString());
        }
        synchronized (this) {
            pending = false;
            if (!closed) result = response.toString();
        }
    }

    private JsonObject exchange(JsonObject request) {
        ResourceLocation dimension = ResourceLocation.parse(request.get("dimension").getAsString());
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        JsonObject response = new JsonObject();
        if (level == null) {
            response.addProperty("error", "Unknown dimension: " + dimension);
            return response;
        }
        fallDamageDisabledLevel = request.has("preventFallDamage") && request.get("preventFallDamage").getAsBoolean()
                ? level : null;
        JsonArray operations = request.getAsJsonArray("operations");
        if (operations.size() > MAX_OPERATIONS) throw new IllegalArgumentException("Too many world operations");
        for (JsonElement operation : operations) {
            validateOperation(operation.getAsJsonArray());
        }
        ResourceLocation stateKey = ResourceLocation.parse(request.get("stateKey").getAsString());
        Item useItem = BuiltInRegistries.ITEM.get(ResourceLocation.parse(request.get("useItem").getAsString()));
        String itemKey = request.get("itemKey").getAsString();
        CommandSourceStack source = server.createCommandSourceStack().withLevel(level).withPermission(2).withSuppressedOutput();
        for (JsonElement element : operations) {
            JsonArray operation = element.getAsJsonArray();
            String verb = operation.get(0).getAsString();
            switch (verb) {
                case "teleport" -> teleport(operation);
                case "rigidSpawn" -> spawnRigidBlock(level, operation);
                case "rigidRemove" -> removeRigidBlock(operation.get(1).getAsString());
                case "rigidGrab" -> grabRigidBlock(operation);
                case "grantDevice", "removeDevice" -> manageDevice(operation, useItem, itemKey);
                default -> server.getCommands().performPrefixedCommand(source, verb + " " + operation.get(1).getAsString());
            }
        }

        String saved = server.getCommandStorage().get(stateKey).getString("json");
        if (request.has("state") && !saved.equals(request.get("state").toString())) {
            CompoundTag state = new CompoundTag();
            saved = request.get("state").toString();
            state.putString("json", saved);
            server.getCommandStorage().set(stateKey, state);
        }
        response.add("state", saved.isEmpty() ? new JsonObject() : JsonParser.parseString(saved));
        response.addProperty("tick", server.getTickCount());
        if (request.has("scene")) syncScene(level, request.get("scene"));
        JsonArray blocks = new JsonArray();
        JsonArray watched = new JsonArray();
        boolean loaded = true;
        for (JsonElement element : request.getAsJsonArray("watch")) {
            JsonArray position = element.getAsJsonArray();
            BlockPos pos = new BlockPos(position.get(0).getAsInt(), position.get(1).getAsInt(), position.get(2).getAsInt());
            boolean available = level.hasChunkAt(pos);
            watched.add(available);
            if (!available) {
                loaded = false;
                blocks.add(false);
                continue;
            }
            BlockState block = level.getBlockState(pos);
            blocks.add(block.hasProperty(BlockStateProperties.POWERED) && block.getValue(BlockStateProperties.POWERED));
        }
        response.add("powered", blocks);
        response.add("watched", watched);
        response.addProperty("loaded", loaded);
        List<Objective> triggers = triggerObjectives(request.getAsJsonArray("triggers"));
        JsonArray players = new JsonArray();
        double rayDistance = request.has("rayDistance") ? request.get("rayDistance").getAsDouble() : 32;
        if (!(rayDistance > 0 && rayDistance <= 96)) throw new IllegalArgumentException("Ray distance must be in (0, 96]");
        DeviceUseTarget target = request.has("deviceUseEvents") && request.get("deviceUseEvents").getAsBoolean()
                ? new DeviceUseTarget(level, useItem, itemKey, rayDistance) : null;
        if (!Objects.equals(deviceUseTarget, target)) {
            deviceUses.clear();
            deviceUseTarget = target;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            players.add(snapshot(player, level, triggers, useItem, itemKey, rayDistance));
        }
        deviceUses.clear();
        response.add("players", players);
        if (request.has("rigidBlocks")) {
            response.add("rigidBlocks", rigidSnapshot());
            response.addProperty("rigidBodyAvailable", NativeBox3D.available());
        }
        return response;
    }

    boolean preventsFallDamage(ServerPlayer player) {
        return player.serverLevel() == fallDamageDisabledLevel;
    }

    void recordItemUse(ServerPlayer player, ItemStack stack) {
        DeviceUseTarget target = deviceUseTarget;
        if (target == null || player.serverLevel() != target.level() || !isDevice(stack, target.item(), target.key())) return;
        JsonArray uses = deviceUses.computeIfAbsent(player.getUUID(), ignored -> new JsonArray());
        if (uses.size() >= 8) return;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 position = player.position();
        JsonObject use = new JsonObject();
        use.add("position", coordinates(position.x, position.y, position.z));
        use.add("eye", coordinates(eye.x, eye.y, eye.z));
        use.add("look", coordinates(look.x, look.y, look.z));
        use.addProperty("sneaking", player.isShiftKeyDown());
        addAim(use, player, eye, look, target.distance());
        uses.add(use);
    }

    private void manageDevice(JsonArray operation, Item item, String marker) {
        ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(operation.get(1).getAsString()));
        if (player == null) return;
        if (operation.get(0).getAsString().equals("removeDevice")) {
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (isDevice(player.getInventory().getItem(slot), item, marker)) player.getInventory().removeItemNoUpdate(slot);
            }
            return;
        }
        if (hasDevice(player, item, marker) || player.getInventory().getFreeSlot() < 0) return;
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(marker, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(operation.get(2).getAsString()));
        stack.set(DataComponents.UNBREAKABLE, new net.minecraft.world.item.component.Unbreakable(false));
        if (player.getMainHandItem().isEmpty()) player.getInventory().setItem(player.getInventory().selected, stack);
        else player.getInventory().add(stack);
    }

    private static boolean hasDevice(ServerPlayer player, Item item, String marker) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isDevice(player.getInventory().getItem(slot), item, marker)) return true;
        }
        return false;
    }

    private static boolean isDevice(ItemStack held, Item item, String marker) {
        return held.is(item) && held.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean(marker);
    }

    private void spawnRigidBlock(ServerLevel level, JsonArray operation) {
        String id = operation.get(1).getAsString();
        if (!NativeBox3D.availableOrWarn()) return;
        if (rigidBlocks.size() >= 16 && !rigidBlocks.containsKey(id)) throw new IllegalArgumentException("Too many rigid blocks");
        JsonArray coords = operation.get(2).getAsJsonArray();
        Vec3 center = new Vec3(coords.get(0).getAsDouble(), coords.get(1).getAsDouble(), coords.get(2).getAsDouble());
        float size = operation.get(4).getAsFloat();
        float mass = operation.get(5).getAsFloat();
        if (!Double.isFinite(center.lengthSqr()) || !(size > 0 && size <= 4 && mass > 0 && mass <= 1000)) {
            throw new IllegalArgumentException("Invalid rigid block dimensions or mass");
        }
        BlockState block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(operation.get(3).getAsString()))
                .orElseThrow().defaultBlockState();
        removeRigidBlock(id);
        rigidBlocks.put(id, new ScriptRigidBlock(level, center, block, size, mass));
    }

    private void removeRigidBlock(String id) {
        ScriptRigidBlock block = rigidBlocks.remove(id);
        if (block != null) block.close();
    }

    private void grabRigidBlock(JsonArray operation) {
        ScriptRigidBlock block = rigidBlocks.get(operation.get(1).getAsString());
        ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(operation.get(2).getAsString()));
        if (block == null || player == null || !player.isAlive()) return;
        if (operation.size() == 3) {
            block.toggle(player, player.getEyePosition(), player.getLookAngle());
            return;
        }
        Vec3 eye = vector(operation.get(3).getAsJsonArray());
        Vec3 look = vector(operation.get(4).getAsJsonArray());
        if (eye.distanceToSqr(player.getEyePosition()) <= 4 && Math.abs(look.lengthSqr() - 1) < 0.01) {
            block.toggle(player, eye, look);
        }
    }

    private JsonObject rigidSnapshot() {
        JsonObject blocks = new JsonObject();
        int tick = server.getTickCount();
        for (Map.Entry<String, ScriptRigidBlock> entry : rigidBlocks.entrySet()) {
            ScriptRigidBlock block = entry.getValue();
            UUID holder = block.holder();
            if (physicsTick != tick) block.step(holder == null ? null : server.getPlayerList().getPlayer(holder));
            Vec3 center = block.center();
            JsonObject snapshot = new JsonObject();
            snapshot.add("position", coordinates(center.x, center.y, center.z));
            if (block.holder() != null) snapshot.addProperty("holder", block.holder().toString());
            blocks.add(entry.getKey(), snapshot);
        }
        physicsTick = tick;
        return blocks;
    }

    private void syncScene(ServerLevel level, JsonElement scene) {
        UUID recipient = scene.isJsonNull() ? null : UUID.fromString(scene.getAsJsonObject().get("player").getAsString());
        ServerPlayer player = recipient == null ? null : server.getPlayerList().getPlayer(recipient);
        if (player == null || player.serverLevel() != level) recipient = null;
        if (scenePlayer != null && !scenePlayer.equals(recipient)) {
            ServerPlayer previous = server.getPlayerList().getPlayer(scenePlayer);
            if (previous != null) ScriptScenePayload.send(previous, level, "");
            sceneJson = null;
        }
        scenePlayer = recipient;
        if (recipient == null) return;
        String json = scene.toString();
        int tick = server.getTickCount();
        if (!json.equals(sceneJson) || tick - sceneTick >= 20) {
            ScriptScenePayload.send(player, level, json);
            sceneJson = json;
            sceneTick = tick;
        }
    }

    private static void validateOperation(JsonArray operation) {
        if (operation.size() == 6 && operation.get(0).getAsString().equals("teleport")) return;
        if (operation.size() == 6 && operation.get(0).getAsString().equals("rigidSpawn")) return;
        if ((operation.size() == 3 || operation.size() == 5) && operation.get(0).getAsString().equals("rigidGrab")) return;
        if (operation.size() == 2 && operation.get(0).getAsString().equals("rigidRemove")) return;
        if (operation.size() == 3 && operation.get(0).getAsString().equals("grantDevice")) return;
        if (operation.size() == 2 && operation.get(0).getAsString().equals("removeDevice")) return;
        if (operation.size() != 2 || !OPERATIONS.contains(operation.get(0).getAsString())) {
            throw new IllegalArgumentException("Unknown script world operation: " + operation);
        }
        String arguments = operation.get(1).getAsString();
        if (arguments.contains("\n") || arguments.contains("\r")) {
            throw new IllegalArgumentException("Operation arguments must fit on one line");
        }
    }

    private void teleport(JsonArray operation) {
        ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(operation.get(1).getAsString()));
        ResourceLocation dimension = ResourceLocation.parse(operation.get(2).getAsString());
        ServerLevel destination = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (player == null || destination == null) return;
        JsonArray pos = operation.get(3).getAsJsonArray();
        player.teleportTo(destination, pos.get(0).getAsDouble(), pos.get(1).getAsDouble(), pos.get(2).getAsDouble(),
                operation.get(4).getAsFloat(), operation.get(5).getAsFloat());
    }

    private List<Objective> triggerObjectives(JsonArray names) {
        Scoreboard scoreboard = server.getScoreboard();
        ArrayList<Objective> objectives = new ArrayList<>();
        for (JsonElement name : names) {
            String id = name.getAsString();
            Objective objective = scoreboard.getObjective(id);
            if (objective == null) {
                objective = scoreboard.addObjective(id, ObjectiveCriteria.TRIGGER, Component.literal(id),
                        ObjectiveCriteria.RenderType.INTEGER, false, null);
            }
            if (objective.getCriteria() != ObjectiveCriteria.TRIGGER) throw new IllegalArgumentException("Expected trigger: " + id);
            objectives.add(objective);
        }
        return objectives;
    }

    private JsonObject snapshot(ServerPlayer player, ServerLevel level, List<Objective> triggers, Item useItem,
                                String itemKey, double rayDistance) {
        JsonObject data = new JsonObject();
        data.addProperty("uuid", player.getStringUUID());
        data.addProperty("name", player.getGameProfile().getName());
        data.addProperty("dimension", player.serverLevel().dimension().location().toString());
        data.addProperty("mode", player.gameMode.getGameModeForPlayer().getName());
        data.addProperty("yaw", player.getYRot());
        data.addProperty("pitch", player.getXRot());
        Vec3 pos = player.position();
        data.add("position", coordinates(pos.x, pos.y, pos.z));
        Vec3 look = player.getLookAngle();
        data.add("look", coordinates(look.x, look.y, look.z));
        Vec3 eye = player.getEyePosition();
        data.add("eye", coordinates(eye.x, eye.y, eye.z));
        data.addProperty("alive", player.isAlive());
        data.addProperty("freeSlot", player.getInventory().getFreeSlot() >= 0);
        JsonObject signals = new JsonObject();
        for (Objective trigger : triggers) {
            ScoreAccess score = server.getScoreboard().getOrCreatePlayerScore(player, trigger);
            if (score.get() > 0) signals.addProperty(trigger.getName(), true);
            if (score.get() != 0) score.set(0);
            score.unlock();
        }
        data.add("signals", signals);
        if (player.serverLevel() != level) return data;
        data.addProperty("uses", player.getStats().getValue(Stats.ITEM_USED.get(useItem)));
        data.addProperty("sneaking", player.isShiftKeyDown());
        BlockClick click = clicks.get(player.getUUID());
        if (click != null && server.getTickCount() - click.tick() <= 4) {
            data.addProperty("clickTick", click.tick());
            data.add("click", coordinates(click.position().getX(), click.position().getY(), click.position().getZ()));
        }
        boolean holdingDevice = isDevice(player.getMainHandItem(), useItem, itemKey);
        data.addProperty("holdingDevice", holdingDevice);
        data.addProperty("hasDevice", holdingDevice || hasDevice(player, useItem, itemKey));
        JsonArray uses = deviceUses.get(player.getUUID());
        if (uses != null) data.add("deviceUses", uses);
        if (holdingDevice) addAim(data, player, eye, look, rayDistance);
        return data;
    }

    private void addAim(JsonObject data, ServerPlayer player, Vec3 eye, Vec3 look, double distance) {
        for (Map.Entry<String, ScriptRigidBlock> entry : rigidBlocks.entrySet()) {
            if (!entry.getValue().aimedBy(player, eye, look)) continue;
            data.addProperty("hitRigidBlock", entry.getKey());
            break;
        }
        BlockHitResult hit = player.serverLevel().clip(new ClipContext(eye, eye.add(look.scale(distance)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos block = hit.getBlockPos();
            data.add("hit", coordinates(block.getX(), block.getY(), block.getZ()));
            data.addProperty("hitFace", hit.getDirection().getName());
            Vec3 point = hit.getLocation();
            data.add("hitPosition", coordinates(point.x, point.y, point.z));
        }
    }

    private static JsonArray coordinates(double x, double y, double z) {
        JsonArray positions = new JsonArray();
        positions.add(x);
        positions.add(y);
        positions.add(z);
        return positions;
    }

    private static Vec3 vector(JsonArray coordinates) {
        return new Vec3(coordinates.get(0).getAsDouble(), coordinates.get(1).getAsDouble(), coordinates.get(2).getAsDouble());
    }

    synchronized void close() {
        closed = true;
        result = null;
        server.execute(() -> {
            for (ScriptRigidBlock block : rigidBlocks.values()) block.close();
            rigidBlocks.clear();
        });
    }
}
