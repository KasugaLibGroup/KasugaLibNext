package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.ParameterSpec;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVarType;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

final class ScriptAnimationParameter {
    private record Flags(boolean sync, boolean ephemeral, boolean externalWritable) {}

    private ScriptAnimationParameter() {}

    static ParameterSpec<?> parse(Id id, JsonObject definition) {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(definition);
        JsonElement fallback = options.values().remove("default");
        if (fallback == null || fallback.isJsonNull()) throw new IllegalArgumentException("An animation parameter requires a default");
        Flags flags = new Flags(options.flag("sync", false), options.flag("ephemeral", false), options.flag("externalWritable", true));
        ParameterSpec<?> parameter = switch (options.string("type", "")) {
            case "bool" -> parameter(id, Boolean.class, Codec.BOOL, fallback, flags);
            case "choice" -> parameter(id, String.class, choice(options), fallback, flags);
            case "int" -> parameter(id, Integer.class, integer(options), fallback, flags);
            case "float" -> parameter(id, Float.class, decimal(options), fallback, flags);
            case "string" -> parameter(id, String.class, text(options), fallback, flags);
            case "vec3" -> parameter(id, Vector3f.class, StateVarType.VEC3.codec().validate(value -> value.isFinite()
                    ? DataResult.success(value) : DataResult.error(() -> "Expected finite vector components")), fallback, flags);
            default -> throw new IllegalArgumentException("Unknown animation parameter type");
        };
        options.finish();
        return parameter;
    }

    private static <T> ParameterSpec<T> parameter(Id id, Class<T> type, Codec<T> codec, JsonElement fallback, Flags flags) {
        T value = codec.parse(JsonOps.INSTANCE, fallback).getOrThrow();
        ParameterSpec.Builder<T> parameter = ParameterSpec.parameter(id, type, codec).defaultValue(value)
                .validator(candidate -> codec.encodeStart(JsonOps.INSTANCE, candidate).result().isPresent())
                .sync(flags.sync()).externalWritable(flags.externalWritable());
        if (flags.ephemeral()) parameter.ephemeral();
        return parameter.build();
    }

    private static Codec<Integer> integer(ScriptContentDefinitions.Options options) {
        int min = options.integer("min", Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        int max = options.integer("max", Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        if (min > max) throw new IllegalArgumentException("Animation parameter min exceeds max");
        return Codec.doubleRange(min, max).validate(value -> value == Math.rint(value)
                ? DataResult.success(value) : DataResult.error(() -> "Expected an integer animation value"))
                .xmap(Double::intValue, Integer::doubleValue);
    }

    private static Codec<Float> decimal(ScriptContentDefinitions.Options options) {
        float min = options.number("min", -Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE);
        float max = options.number("max", Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE);
        if (min > max) throw new IllegalArgumentException("Animation parameter min exceeds max");
        return Codec.floatRange(min, max);
    }

    private static Codec<String> text(ScriptContentDefinitions.Options options) {
        int limit = options.integer("maxLength", 256, 1, 1024);
        return Codec.STRING.validate(value -> value.length() <= limit
                ? DataResult.success(value) : DataResult.error(() -> "Animation text exceeds " + limit + " characters"));
    }

    private static Codec<String> choice(ScriptContentDefinitions.Options options) {
        if (!(options.values().remove("values") instanceof JsonArray list) || list.isEmpty() || list.size() > 64) {
            throw new IllegalArgumentException("Expected 1–64 animation choices");
        }
        Set<String> choices = new HashSet<>();
        for (JsonElement item : list) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString() || item.getAsString().length() > 128
                    || !choices.add(item.getAsString())) throw new IllegalArgumentException("Expected distinct animation choice strings");
        }
        return Codec.STRING.validate(value -> choices.contains(value)
                ? DataResult.success(value) : DataResult.error(() -> "Unknown animation choice: " + value));
    }
}
