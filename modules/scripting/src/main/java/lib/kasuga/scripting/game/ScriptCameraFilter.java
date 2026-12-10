package lib.kasuga.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import lib.kasuga.rendering.output.mc.CameraRenderFilter;
import net.minecraft.advancements.critereon.StatePropertiesPredicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ScriptCameraFilter {
    private static final CameraRenderFilter.BlockRule NO_BLOCKS = (x, y, z, state) -> false;
    private static final CameraRenderFilter.EntityRule NO_ENTITIES = (x, y, z, entity) -> false;
    private static final CameraRenderFilter.PositionRule NO_PARTICLES = (x, y, z) -> false;

    private ScriptCameraFilter() {}

    static CameraRenderFilter parse(JsonElement definition) {
        if (definition == null) return CameraRenderFilter.ALL;
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(object(definition, "filter"));
        CameraRenderFilter preset = switch (options.string("preset", "all")) {
            case "all" -> CameraRenderFilter.ALL;
            case "godview" -> CameraRenderFilter.GOD_VIEW;
            default -> throw new IllegalArgumentException("Unknown camera filter preset");
        };

        JsonElement blocks = options.values().remove("blocks");
        if (isBoolean(blocks)) {
            if (!blocks.getAsBoolean()) preset = preset.withBlocks(NO_BLOCKS);
        } else if (blocks != null) {
            ScriptContentDefinitions.Options blockOptions = new ScriptContentDefinitions.Options(object(blocks, "blocks"));
            AABB bounds = bounds(blockOptions.values().remove("bounds"));
            List<BlockMatch> include = matches(blockOptions.values().remove("include"));
            List<BlockMatch> exclude = matches(blockOptions.values().remove("exclude"));
            blockOptions.finish();
            if (bounds != null || include != null || exclude != null) {
                preset = preset.withBlocks(new Blocks(bounds, include, exclude));
            }
        }

        JsonElement entities = options.values().remove("entities");
        if (isBoolean(entities)) {
            if (!entities.getAsBoolean()) preset = preset.withEntities(NO_ENTITIES);
        } else if (entities != null) {
            AABB bounds = bounds(entities);
            preset = preset.withEntities((x, y, z, entity) -> bounds.contains(x, y, z));
        }

        JsonElement particles = options.values().remove("particles");
        if (isBoolean(particles)) {
            if (!particles.getAsBoolean()) preset = preset.withParticles(NO_PARTICLES);
        } else if (particles != null) {
            AABB bounds = bounds(particles);
            preset = preset.withParticles(bounds::contains);
        }

        options.finish();
        return preset;
    }

    private static AABB bounds(JsonElement definition) {
        if (definition == null) return null;
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(object(definition, "bounds"));
        Vec3 min = point(options.values().remove("min"));
        Vec3 max = point(options.values().remove("max"));
        options.finish();
        if (min.x >= max.x || min.y >= max.y || min.z >= max.z) {
            throw new IllegalArgumentException("Camera bounds require min < max on each axis");
        }
        return new AABB(min, max);
    }

    private static Vec3 point(JsonElement value) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException("Camera bounds require [x, y, z]");
        }
        JsonArray point = value.getAsJsonArray();
        double[] axes = new double[3];
        for (int i = 0; i < axes.length; i++) {
            JsonElement axis = point.get(i);
            if (!axis.isJsonPrimitive() || !axis.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("Camera bounds require numeric coordinates");
            }
            axes[i] = GameData.coordinate(axis.getAsNumber());
        }
        return new Vec3(axes[0], axes[1], axes[2]);
    }

    private static List<BlockMatch> matches(JsonElement definition) {
        if (definition == null) return null;
        if (!definition.isJsonArray() || definition.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected an array of up to 64 camera block matches");
        }
        List<BlockMatch> result = new ArrayList<>();
        for (JsonElement entry : definition.getAsJsonArray()) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(object(entry, "block match"));
            String id = options.string("id", null);
            String tag = options.string("tag", null);
            JsonElement state = options.values().remove("state");
            options.finish();
            if (id == null && tag == null && state == null) throw new IllegalArgumentException("Expected id, tag or state");
            result.add(new BlockMatch(id == null ? null : GameData.id(id),
                    tag == null ? null : TagKey.create(Registries.BLOCK, GameData.id(tag)),
                    state == null ? null : properties(object(state, "block state"))));
        }
        return List.copyOf(result);
    }

    private static StatePropertiesPredicate properties(JsonObject source) {
        JsonObject encoded = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) {
                ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(value.getAsJsonObject());
                JsonElement min = options.values().remove("min");
                JsonElement max = options.values().remove("max");
                options.finish();
                if (min == null && max == null) throw new IllegalArgumentException("Expected min or max for " + entry.getKey());
                JsonObject range = new JsonObject();
                if (min != null) range.add("min", propertyValue(min));
                if (max != null) range.add("max", propertyValue(max));
                encoded.add(entry.getKey(), range);
            } else {
                encoded.add(entry.getKey(), propertyValue(value));
            }
        }
        return StatePropertiesPredicate.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
    }

    private static JsonPrimitive propertyValue(JsonElement value) {
        if (!(value instanceof JsonPrimitive primitive)) {
            throw new IllegalArgumentException("Expected a block state property value");
        }
        if (primitive.isNumber()) {
            try {
                return new JsonPrimitive(Integer.toString(primitive.getAsBigDecimal().intValueExact()));
            } catch (ArithmeticException invalid) {
                throw new IllegalArgumentException("Expected an integer block state property value", invalid);
            }
        }
        return new JsonPrimitive(primitive.getAsString());
    }

    private static boolean isBoolean(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
    }

    private static JsonObject object(JsonElement value, String description) {
        if (!value.isJsonObject()) throw new IllegalArgumentException("Expected an object for " + description);
        return value.getAsJsonObject().deepCopy();
    }

    private record BlockMatch(ResourceLocation id, TagKey<Block> tag, StatePropertiesPredicate properties) {
        boolean test(BlockState state) {
            return (id == null || id.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock())))
                    && (tag == null || state.is(tag)) && (properties == null || properties.matches(state));
        }
    }

    private record Blocks(AABB bounds, List<BlockMatch> include, List<BlockMatch> exclude)
            implements CameraRenderFilter.BlockRule {
        @Override
        public boolean test(int x, int y, int z, BlockState state) {
            return (bounds == null || bounds.contains(x, y, z))
                    && (include == null || anyMatches(include, state))
                    && (exclude == null || !anyMatches(exclude, state));
        }

        private static boolean anyMatches(List<BlockMatch> rules, BlockState state) {
            for (BlockMatch rule : rules) if (rule.test(state)) return true;
            return false;
        }
    }
}
