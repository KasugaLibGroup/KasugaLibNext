package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptEntities implements ReusableScriptHandle {
    private record Address(ResourceLocation dimension, UUID uuid) {}

    private final ScriptGame game;
    private final GameHandles<Address, ScriptEntity> handles = new GameHandles<>();

    ScriptEntities(ScriptGame game) { this.game = game; }

    @Api
    public ScriptEntity get(String dimension, String uuid) {
        game.requireOwner();
        game.runtime.server();
        return at(GameData.id(dimension), UUID.fromString(uuid));
    }

    ScriptEntity at(ResourceLocation dimension, UUID uuid) {
        return handles.get(new Address(dimension, uuid),
                address -> new ScriptEntity(game, address.dimension(), address.uuid()));
    }

    ScriptEntity at(Entity entity) {
        ScriptEntity handle = at(entity.level().dimension().location(), entity.getUUID());
        handle.remember(entity);
        return handle;
    }

    @Api
    public void players(ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        game.call(callback, () -> {
            List<Map<String, Object>> players = new ArrayList<>();
            for (ServerPlayer player : game.runtime.server().getPlayerList().getPlayers()) {
                players.add(ScriptEntity.snapshot(player));
            }
            return players;
        });
    }

    @Api
    public void near(String dimension, Number x, Number y, Number z, Number radius, int limit, ScriptFunction callback)
            throws ScriptException {
        find(dimension, null, x, y, z, radius, limit, callback);
    }

    @Api
    public void near(String dimension, String typeId, Number x, Number y, Number z, Number radius, int limit,
                     ScriptFunction callback) throws ScriptException {
        find(dimension, GameData.id(typeId), x, y, z, radius, limit, callback);
    }

    private void find(String dimension, @Nullable ResourceLocation type, Number x, Number y, Number z,
                      Number radius, int limit, ScriptFunction callback) throws ScriptException {
        ResourceLocation levelId = GameData.id(dimension);
        Vec3 center = new Vec3(GameData.coordinate(x), GameData.coordinate(y), GameData.coordinate(z));
        double distance = GameData.coordinate(radius);
        if (distance <= 0 || distance > 128 || limit < 1 || limit > 512) {
            throw new IllegalArgumentException("Entity query requires radius in (0, 128] and limit in [1, 512]");
        }
        AABB bounds = new AABB(center, center).inflate(distance);
        double squared = distance * distance;
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(levelId);
            EntityTypeTest<Entity, ? extends Entity> filter = type == null ? EntityTypeTest.forClass(Entity.class)
                    : BuiltInRegistries.ENTITY_TYPE.getOptional(type)
                            .orElseThrow(() -> new IllegalArgumentException("Unknown entity type: " + type));
            List<Entity> matches = new ArrayList<>();
            level.getEntities(filter, bounds, entity -> !entity.isRemoved() && entity.distanceToSqr(center) <= squared, matches, limit);
            List<Map<String, Object>> snapshots = new ArrayList<>(matches.size());
            for (Entity entity : matches) snapshots.add(ScriptEntity.snapshot(entity));
            return snapshots;
        });
    }

    @Api
    public void spawn(String dimension, String typeId, Number x, Number y, Number z, ScriptFunction callback)
            throws ScriptException {
        ResourceLocation levelId = GameData.id(dimension);
        ResourceLocation id = GameData.id(typeId);
        double px = GameData.coordinate(x);
        double py = GameData.coordinate(y);
        double pz = GameData.coordinate(z);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(levelId);
            BlockPos position = BlockPos.containing(px, py, pz);
            ScriptGameRuntime.requireLoaded(level, position);
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown entity type: " + id));
            Entity entity = type.create(level);
            if (entity == null) throw new IllegalArgumentException("Entity type cannot be spawned: " + id);
            entity.moveTo(px, py, pz, 0, 0);
            if (entity instanceof Mob mob) {
                net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(
                        mob, level, level.getCurrentDifficultyAt(position), MobSpawnType.COMMAND, null);
            }
            if (!level.addFreshEntity(entity)) throw new IllegalStateException("Entity spawn was rejected: " + id);
            at(entity);
            return ScriptEntity.snapshot(entity);
        });
    }

    @Api
    public int on(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().on("entity." + event, id, callback);
    }

    @Api
    public int intercept(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().intercept("entity." + event, id, callback);
    }

    @Api
    public int behavior(String id, String hook, ScriptFunction callback) throws ScriptException {
        return game.behavior(ScriptContentKind.ENTITY, id, hook, callback);
    }
}
