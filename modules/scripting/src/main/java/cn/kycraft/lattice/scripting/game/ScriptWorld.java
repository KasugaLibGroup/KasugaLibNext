package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ScriptWorld implements ReusableScriptHandle {
    private static final int REGION_LIMIT = 4096;
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final GameHandles<ChunkPos, ScriptChunk> chunks = new GameHandles<>();

    ScriptWorld(ScriptGame game, ResourceLocation dimension) {
        this.game = game;
        this.dimension = dimension;
    }

    @Api public String dimension() { return dimension.toString(); }

    @Api
    public ScriptBlock block(int x, int y, int z) {
        return game.blocks().at(dimension(), x, y, z);
    }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> snapshot(level()));
    }

    @Api
    public void chunk(int chunkX, int chunkZ, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> chunkSnapshot(level(), chunkX, chunkZ));
    }

    @Api
    public ScriptChunk chunkHandle(int chunkX, int chunkZ) {
        game.requireOwner();
        return chunks.get(new ChunkPos(chunkX, chunkZ), position -> new ScriptChunk(game, dimension, position));
    }

    static @Nullable Map<String, Object> chunkSnapshot(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) return null;
        FullChunkStatus status = chunk.getFullStatus();
        if (status == null || !status.isOrAfter(FullChunkStatus.FULL)) return null;
        return Map.of("dimension", level.dimension().location().toString(), "chunkX", chunkX, "chunkZ", chunkZ,
                "status", status.name().toLowerCase(Locale.ROOT));
    }

    @Api
    public void biomeAt(int x, int y, int z, ScriptFunction callback) throws ScriptException {
        BlockPos pos = new BlockPos(x, y, z);
        game.call(callback, () -> {
            ServerLevel level = level();
            ScriptGameRuntime.requireLoaded(level, pos);
            return level.getBiome(pos).unwrapKey().map(ResourceKey::location).map(ResourceLocation::toString).orElse(null);
        });
    }

    @Api
    public void heightAt(int x, int z, String type, ScriptFunction callback) throws ScriptException {
        Heightmap.Types heightmap = switch (type) {
            case "world_surface" -> Heightmap.Types.WORLD_SURFACE;
            case "ocean_floor" -> Heightmap.Types.OCEAN_FLOOR;
            case "motion_blocking" -> Heightmap.Types.MOTION_BLOCKING;
            case "motion_blocking_no_leaves" -> Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
            default -> throw new IllegalArgumentException("Unknown live heightmap: " + type);
        };
        game.call(callback, () -> {
            ServerLevel level = level();
            ScriptGameRuntime.requireLoaded(level, new BlockPos(x, level.getMinBuildHeight(), z));
            return level.getHeight(heightmap, x, z);
        });
    }

    @Api
    public void blocks(int x, int y, int z, int endX, int endY, int endZ, ScriptFunction callback) throws ScriptException {
        BlockPos min = new BlockPos(Math.min(x, endX), Math.min(y, endY), Math.min(z, endZ));
        BlockPos max = new BlockPos(Math.max(x, endX), Math.max(y, endY), Math.max(z, endZ));
        game.call(callback, () -> {
            ServerLevel level = level();
            ScriptStructures.checkRegion(level, min, max, REGION_LIMIT);
            List<Map<String, Object>> snapshots = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                snapshots.add(ScriptBlock.snapshot(dimension, pos, level.getBlockState(pos)));
            }
            return snapshots;
        });
    }

    @Api
    public void fill(int x, int y, int z, int endX, int endY, int endZ, String id, ScriptValue values,
                     ScriptFunction callback) throws ScriptException {
        BlockPos min = new BlockPos(Math.min(x, endX), Math.min(y, endY), Math.min(z, endZ));
        BlockPos max = new BlockPos(Math.max(x, endX), Math.max(y, endY), Math.max(z, endZ));
        ResourceLocation type = GameData.id(id);
        JsonObject properties = GameData.object(values);
        game.call(callback, () -> {
            ServerLevel level = level();
            ScriptStructures.checkRegion(level, min, max, REGION_LIMIT);
            BlockState state = ScriptBlock.state(type, properties);
            int changes = 0;
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                if (level.setBlock(pos, state, Block.UPDATE_ALL)) changes++;
            }
            return changes;
        });
    }

    @Api
    public void raycast(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        Vec3 from = endpoint(options.values().remove("from"));
        Vec3 to = endpoint(options.values().remove("to"));
        ClipContext.Block blocks = ClipContext.Block.valueOf(options.string("blocks", "collider").toUpperCase(Locale.ROOT));
        ClipContext.Fluid fluids = ClipContext.Fluid.valueOf(options.string("fluids", "none").toUpperCase(Locale.ROOT));
        options.finish();
        if (from.distanceToSqr(to) > 128 * 128) throw new IllegalArgumentException("World ray must be at most 128 blocks long");
        game.call(callback, () -> {
            ServerLevel level = level();
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(from));
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(to));
            BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
                ScriptGameRuntime.requireLoaded(world, pos);
                return null;
            }, world -> null);
            BlockHitResult hit = level.clip(new ClipContext(from, to, blocks, fluids, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS) return null;
            BlockPos pos = hit.getBlockPos();
            Vec3 point = hit.getLocation();
            return Map.of("block", game.blocks().atFromHost(dimension, pos), "face", hit.getDirection().getName(),
                    "position", List.of(point.x, point.y, point.z), "inside", hit.isInside());
        });
    }

    private static Vec3 endpoint(@Nullable JsonElement value) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException("A world ray endpoint needs three coordinates");
        }
        double[] components = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            JsonElement coordinate = value.getAsJsonArray().get(axis);
            if (!coordinate.isJsonPrimitive() || !coordinate.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("Expected numeric world ray coordinate");
            }
            components[axis] = GameData.coordinate(coordinate.getAsNumber());
        }
        return new Vec3(components[0], components[1], components[2]);
    }

    @Api
    public void spawn(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            ServerLevel level = level();
            BlockPos spawn = level.getSharedSpawnPos();
            return Map.of("x", spawn.getX(), "y", spawn.getY(), "z", spawn.getZ(), "angle", level.getSharedSpawnAngle());
        });
    }

    @Api
    public void setSpawn(int x, int y, int z, Number angle, ScriptFunction callback) throws ScriptException {
        BlockPos position = new BlockPos(x, y, z);
        double yaw = GameData.coordinate(angle);
        game.call(callback, () -> {
            ServerLevel level = overworld();
            ScriptGameRuntime.requireLoaded(level, position);
            level.setDefaultSpawnPos(position, (float) (yaw % 360));
            return true;
        });
    }

    @Api
    public void gameRules(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> ScriptGameRules.snapshot(level().getGameRules()));
    }

    @Api
    public void setGameRule(String rule, ScriptValue value, ScriptFunction callback) throws ScriptException {
        JsonElement input = GameData.json(value, 128);
        game.call(callback, () -> ScriptGameRules.set(overworld().getServer(), rule, input));
    }

    @Api
    public void border(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            WorldBorder border = level().getWorldBorder();
            return Map.of("centerX", border.getCenterX(), "centerZ", border.getCenterZ(),
                    "size", border.getSize(), "target", border.getLerpTarget(), "remainingMilliseconds", (double) border.getLerpRemainingTime(),
                    "damagePerBlock", border.getDamagePerBlock(), "safeZone", border.getDamageSafeZone(),
                    "warningDistance", border.getWarningBlocks(), "warningSeconds", border.getWarningTime());
        });
    }

    @Api
    public void setBorder(Number centerX, Number centerZ, Number size, int seconds, ScriptFunction callback) throws ScriptException {
        double x = GameData.coordinate(centerX);
        double z = GameData.coordinate(centerZ);
        double diameter = GameData.coordinate(size);
        if (Math.abs(x) > 29_999_984 || Math.abs(z) > 29_999_984 || diameter < 1 || diameter > 59_999_968 || seconds < 0) {
            throw new IllegalArgumentException("Invalid world border center, diameter or transition duration");
        }
        game.call(callback, () -> {
            WorldBorder border = overworld().getWorldBorder();
            border.setCenter(x, z);
            if (seconds == 0) border.setSize(diameter);
            else border.lerpSizeBetween(border.getSize(), diameter, seconds * 1000L);
            return true;
        });
    }

    @Api
    public void setDayTime(Number ticks, ScriptFunction callback) throws ScriptException {
        double time = GameData.coordinate(ticks);
        if (time < 0 || time > 9_007_199_254_740_991L || time != Math.rint(time)) {
            throw new IllegalArgumentException("Day time must be a nonnegative safe integer");
        }
        game.call(callback, () -> {
            ServerLevel level = overworld();
            level.setDayTime((long) time);
            level.getServer().forceTimeSynchronization();
            return true;
        });
    }

    @Api
    public void setWeather(String type, int duration, ScriptFunction callback) throws ScriptException {
        if (duration < 1) throw new IllegalArgumentException("Weather duration must be positive");
        boolean clear = type.equals("clear");
        boolean thunder = type.equals("thunder");
        if (!clear && !thunder && !type.equals("rain")) throw new IllegalArgumentException("Unknown weather: " + type);
        game.call(callback, () -> {
            overworld().setWeatherParameters(clear ? duration : 0, clear ? 0 : duration, !clear, thunder);
            return true;
        });
    }

    private ServerLevel level() { return game.runtime.level(dimension); }

    private ServerLevel overworld() {
        ServerLevel level = level();
        if (level != level.getServer().overworld()) {
            throw new IllegalStateException("This operation requires the overworld");
        }
        return level;
    }

    static Map<String, Object> snapshot(ServerLevel level) {
        Map<String, Object> world = new LinkedHashMap<>();
        world.put("dimension", level.dimension().location().toString());
        world.put("gameTime", (double) level.getGameTime());
        world.put("dayTime", (double) level.getDayTime());
        world.put("minY", level.getMinBuildHeight());
        world.put("maxY", level.getMaxBuildHeight());
        world.put("difficulty", level.getDifficulty().getKey());
        world.put("hasSkylight", level.dimensionType().hasSkyLight());
        world.put("weather", weather(level));
        return world;
    }

    private static String weather(ServerLevel level) {
        if (level.getLevelData().isThundering()) return "thunder";
        return level.getLevelData().isRaining() ? "rain" : "clear";
    }
}
