package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Provides structure pattern queries and block-pattern placement operations. */
public final class ScriptStructures implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptStructures(ScriptGame game) { this.game = game; }

    @Api public void list(String namespace, int limit, ScriptFunction callback) throws ScriptException {
        if (limit < 1 || limit > 4096) throw new IllegalArgumentException("Structure result limit must be 1–4096");
        game.call(callback, () -> manager().listTemplates()
                .filter(id -> namespace.isEmpty() || id.getNamespace().equals(namespace))
                .distinct().sorted().limit(limit).map(ResourceLocation::toString).toList());
    }

    @Api public void info(String id, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = GameData.id(id);
        game.call(callback, () -> manager().get(key).map(template -> snapshot(key, template)).orElse(null));
    }

    @Api public void starts(String dimension, int chunkX, int chunkZ, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) throw new IllegalStateException("Structure start chunk is not loaded");
            List<Map<String, Object>> starts = new ArrayList<>();
            for (StructureStart start : chunk.getAllStarts().values()) {
                if (!start.isValid()) continue;
                ResourceLocation key = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
                if (key == null) continue;
                BoundingBox bounds = start.getBoundingBox();
                starts.add(Map.of("id", key.toString(), "min", List.of(bounds.minX(), bounds.minY(), bounds.minZ()),
                        "max", List.of(bounds.maxX(), bounds.maxY(), bounds.maxZ()), "pieces", start.getPieces().size()));
            }
            return starts;
        });
    }

    @Api public void place(String dimension, String id, int x, int y, int z, String rotation, boolean entities,
                           ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        ResourceLocation key = GameData.id(id);
        BlockPos position = new BlockPos(x, y, z);
        Rotation turn = Rotation.valueOf(rotation.toUpperCase(Locale.ROOT));
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            StructureTemplate template = manager().get(key).orElseThrow(() -> new IllegalArgumentException("Unknown structure: " + id));
            StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(turn).setIgnoreEntities(!entities);
            BoundingBox bounds = template.getBoundingBox(settings, position);
            checkRegion(level, new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                    new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()), 32_768);
            return template.placeInWorld(level, position, position, settings, level.getRandom(), Block.UPDATE_ALL);
        });
    }

    @Api public void save(String dimension, String id, int x, int y, int z, int endX, int endY, int endZ,
                          boolean entities, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        if (!game.contentOwner) throw new IllegalStateException("Saving a structure requires an installed content package");
        ResourceLocation key = ScriptContentKind.BLOCK.id(game.packageName, id);
        BlockPos min = new BlockPos(Math.min(x, endX), Math.min(y, endY), Math.min(z, endZ));
        BlockPos max = new BlockPos(Math.max(x, endX), Math.max(y, endY), Math.max(z, endZ));
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            checkRegion(level, min, max, 32_768);
            StructureTemplateManager manager = manager();
            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, min, max.subtract(min).offset(1, 1, 1), entities, null);
            template.setAuthor(game.packageName);
            StructureTemplate destination = manager.getOrCreate(key);
            CompoundTag previous = destination.save(new CompoundTag());
            try {
                destination.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), template.save(new CompoundTag()));
                if (manager.save(key)) return true;
            } catch (RuntimeException failure) {
                destination.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), previous);
                throw failure;
            }
            destination.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), previous);
            return false;
        });
    }

    static void checkRegion(ServerLevel level, BlockPos min, BlockPos max, int limit) {
        ScriptGameRuntime.requireLoaded(level, min);
        ScriptGameRuntime.requireLoaded(level, max);
        long x = (long) max.getX() - min.getX() + 1;
        long y = (long) max.getY() - min.getY() + 1;
        long z = (long) max.getZ() - min.getZ() + 1;
        if (x < 1 || y < 1 || z < 1 || x > limit || y > limit || z > limit || x * y * z > limit) {
            throw new IllegalArgumentException("Region exceeds " + limit + " blocks");
        }
        if (!level.hasChunksAt(min, max)) throw new IllegalStateException("Region contains unloaded chunks");
    }

    private StructureTemplateManager manager() { return game.runtime.server().getStructureManager(); }

    private static Map<String, Object> snapshot(ResourceLocation id, StructureTemplate template) {
        Vec3i size = template.getSize();
        return Map.of("id", id.toString(), "size", List.of(size.getX(), size.getY(), size.getZ()), "author", template.getAuthor());
    }
}
