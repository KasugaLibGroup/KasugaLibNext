package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** One package-owned NeoForge config spec, registered during native content registration. */
final class ScriptNativeConfig {
    private final ModConfigSpec spec;
    private final Map<String, Setting<?>> fields;

    private ScriptNativeConfig(ModConfigSpec spec, Map<String, Setting<?>> fields) {
        this.spec = spec;
        this.fields = Map.copyOf(fields);
    }

    private record Setting<T>(ModConfigSpec.ConfigValue<T> value, Function<JsonElement, T> parse) {
        Edit edit(JsonElement json) {
            T next = parse.apply(json);
            T previous = value.get();
            return new Edit(() -> value.set(next), () -> value.set(previous));
        }
    }

    private record Edit(Runnable apply, Runnable restore) {}

    static ModConfig.Type type(String name) {
        return switch (name) {
            case "client" -> ModConfig.Type.CLIENT;
            case "server" -> ModConfig.Type.SERVER;
            case "common" -> ModConfig.Type.COMMON;
            case "startup" -> ModConfig.Type.STARTUP;
            default -> throw new IllegalArgumentException("Unknown NeoForge config scope: " + name);
        };
    }

    static ScriptNativeConfig parse(JsonObject definition) {
        if (definition.isEmpty() || definition.size() > 64) {
            throw new IllegalArgumentException("Expected 1–64 NeoForge config fields");
        }
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        Map<String, Setting<?>> settings = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : definition.entrySet()) {
            String key = entry.getKey();
            if (!key.matches("[A-Za-z_][A-Za-z0-9_-]{0,63}")) throw new IllegalArgumentException("Invalid config field: " + key);
            JsonObject values = StrictResourceJson.object(entry.getValue());
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(values);
            String type = options.string("type", "");
            String comment = options.string("comment", "");
            if (comment.length() > 512) throw new IllegalArgumentException("Config comment is too long");
            if (!comment.isBlank()) builder.comment(comment);
            JsonElement initial = values.remove("default");
            Setting<?> field = switch (type) {
                case "boolean" -> new Setting<>(builder.define(key, bool(initial, key)), value -> bool(value, key));
                case "string" -> new Setting<>(builder.define(key, string(initial, key), value ->
                        value instanceof String text && text.length() <= 1024), value -> string(value, key));
                case "integer" -> integer(builder, options, key, initial);
                case "number" -> number(builder, options, key, initial);
                default -> throw new IllegalArgumentException("Unknown NeoForge config field type: " + type);
            };
            options.finish();
            settings.put(key, field);
        }
        return new ScriptNativeConfig(builder.build(), settings);
    }

    private static Setting<Integer> integer(ModConfigSpec.Builder builder, ScriptContentDefinitions.Options options,
                                             String key, JsonElement initial) {
        int min = options.integer("min", Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        int max = options.integer("max", Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
        Function<JsonElement, Integer> parse = value -> {
            double number = finiteNumber(value, key, min, max);
            if (number != Math.rint(number)) throw new IllegalArgumentException("Expected an integer for " + key);
            return (int) number;
        };
        return new Setting<>(builder.defineInRange(key, parse.apply(initial), min, max), parse);
    }

    private static Setting<Double> number(ModConfigSpec.Builder builder, ScriptContentDefinitions.Options options,
                                           String key, JsonElement initial) {
        double min = options.numberInRange("min", -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE);
        double max = options.numberInRange("max", Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE);
        Function<JsonElement, Double> parse = value -> finiteNumber(value, key, min, max);
        return new Setting<>(builder.defineInRange(key, parse.apply(initial), min, max), parse);
    }

    private static boolean bool(JsonElement value, String key) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("Expected a boolean for " + key);
        }
        return value.getAsBoolean();
    }

    private static String string(JsonElement value, String key) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().length() > 1024) {
            throw new IllegalArgumentException("Expected a string of at most 1024 characters for " + key);
        }
        return value.getAsString();
    }

    private static double finiteNumber(JsonElement value, String key, double min, double max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Expected a number for " + key);
        }
        double number = value.getAsDouble();
        if (!Double.isFinite(number) || number < min || number > max) {
            throw new IllegalArgumentException("Expected " + key + " to be in [" + min + ", " + max + "]");
        }
        return number;
    }

    void register(ModContainer container, String namespace, ModConfig.Type type) {
        container.registerConfig(type, spec, "lattice-script-" + namespace + "-" + type.name().toLowerCase(Locale.ROOT) + ".toml");
    }

    synchronized Map<String, Object> snapshot() {
        if (!spec.isLoaded()) throw new IllegalStateException("NeoForge config is not loaded on this side");
        Map<String, Object> result = new LinkedHashMap<>();
        fields.forEach((key, field) -> result.put(key, field.value().get()));
        return result;
    }

    synchronized Map<String, Object> update(JsonObject changes) {
        if (!spec.isLoaded()) throw new IllegalStateException("NeoForge config is not loaded on this side");
        List<Edit> edits = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : changes.entrySet()) {
            Setting<?> field = fields.get(entry.getKey());
            if (field == null) throw new IllegalArgumentException("Unknown NeoForge config field: " + entry.getKey());
            edits.add(field.edit(entry.getValue()));
        }
        int applied = 0;
        try {
            for (Edit edit : edits) {
                edit.apply().run();
                applied++;
            }
            if (applied > 0) spec.save();
        } catch (RuntimeException failure) {
            for (int i = applied - 1; i >= 0; i--) {
                try { edits.get(i).restore().run(); }
                catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            }
            throw failure;
        }
        return snapshot();
    }
}
