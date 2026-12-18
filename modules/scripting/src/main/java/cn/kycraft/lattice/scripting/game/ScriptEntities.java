package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Provides script entity lookup, spawning, and interaction operations. */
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
            Entity entity = create(level, id);
            entity.moveTo(px, py, pz, 0, 0);
            if (entity instanceof Mob mob) {
                net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(
                        mob, level, level.getCurrentDifficultyAt(position), MobSpawnType.COMMAND, null);
            }
            return add(level, id, entity);
        });
    }

    @Api public void launch(String dimension, String typeId, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ResourceLocation levelId = GameData.id(dimension);
        ResourceLocation id = GameData.id(typeId);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        Vec3 position = new Vec3(options.numberInRange("x", 0, -30_000_000, 30_000_000),
                options.numberInRange("y", 0, -30_000_000, 30_000_000), options.numberInRange("z", 0, -30_000_000, 30_000_000));
        Vec3 velocity = new Vec3(options.number("vx", 0, -8, 8), options.number("vy", 0, -8, 8), options.number("vz", 0, -8, 8));
        if (velocity.lengthSqr() < 1e-8 || velocity.lengthSqr() > 64) {
            throw new IllegalArgumentException("Projectile velocity must be non-zero and at most eight blocks per tick");
        }
        String owner = options.string("owner", "");
        UUID ownerId = owner.isEmpty() ? null : UUID.fromString(owner);
        options.finish();
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(levelId);
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(position));
            Entity source = ownerId == null ? null : level.getEntity(ownerId);
            if (ownerId != null && (source == null || source.isRemoved())) throw new IllegalArgumentException("Projectile owner is not loaded");
            if (!(create(level, id) instanceof Projectile projectile)) throw new IllegalArgumentException("Expected a projectile type: " + id);
            projectile.setOwner(source);
            projectile.moveTo(position.x, position.y, position.z, 0, 0);
            projectile.shoot(velocity.x, velocity.y, velocity.z, (float) velocity.length(), 0);
            return add(level, id, projectile);
        });
    }

    private static Entity create(ServerLevel level, ResourceLocation id) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown entity type: " + id));
        Entity entity = type.create(level);
        if (entity == null) throw new IllegalArgumentException("Entity type cannot be spawned: " + id);
        return entity;
    }

    private Map<String, Object> add(ServerLevel level, ResourceLocation id, Entity entity) {
        if (!level.addFreshEntity(entity)) throw new IllegalStateException("Entity spawn was rejected: " + id);
        at(entity);
        return ScriptEntity.snapshot(entity);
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
