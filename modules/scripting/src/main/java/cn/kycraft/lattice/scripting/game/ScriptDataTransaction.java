package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A validated compare-and-set request. All conditions see the same original compound. */
record ScriptDataTransaction(List<Condition> conditions, Map<String, String> writes, Set<String> removals) {
    record Condition(String name, @Nullable JsonElement expected) {
        boolean matches(CompoundTag values) {
            if (!values.contains(name, Tag.TAG_STRING)) return expected == null;
            return expected != null && expected.equals(GameData.json(values.getString(name)));
        }
    }

    static ScriptDataTransaction parse(JsonObject request) {
        StrictResourceJson.fields(request, "expect", "set", "remove");
        List<Condition> conditions = new ArrayList<>();
        Set<String> conditionKeys = new LinkedHashSet<>();
        for (JsonElement element : StrictResourceJson.array(request, "expect")) {
            JsonObject condition = StrictResourceJson.object(element);
            StrictResourceJson.fields(condition, "key", "value", "missing");
            String name = GameData.name(StrictResourceJson.string(condition, "key"));
            if (!conditionKeys.add(name)) throw new IllegalArgumentException("Duplicate condition for saved key: " + name);
            if (condition.has("value") && !condition.has("missing")) {
                conditions.add(new Condition(name, condition.get("value")));
            } else if (!condition.has("value") && new JsonPrimitive(true).equals(condition.get("missing"))) {
                conditions.add(new Condition(name, null));
            } else {
                throw new IllegalArgumentException("Expected value or missing: true for saved key: " + name);
            }
        }

        Map<String, String> writes = new LinkedHashMap<>();
        if (request.has("set")) {
            for (Map.Entry<String, JsonElement> entry : StrictResourceJson.object(request.get("set")).entrySet()) {
                writes.put(GameData.name(entry.getKey()), GameData.encodeJson(entry.getValue(), ScriptWorldData.MAX_VALUE_LENGTH));
            }
        }
        Set<String> removals = new LinkedHashSet<>();
        for (JsonElement element : StrictResourceJson.array(request, "remove")) {
            String name = name(element);
            if (writes.containsKey(name)) throw new IllegalArgumentException("Cannot set and remove the same saved key: " + name);
            removals.add(name);
        }
        return new ScriptDataTransaction(List.copyOf(conditions), Map.copyOf(writes), Set.copyOf(removals));
    }

    boolean matches(CompoundTag values) {
        for (Condition condition : conditions) if (!condition.matches(values)) return false;
        return true;
    }

    CompoundTag apply(CompoundTag values) {
        CompoundTag updated = values.copy();
        for (String name : removals) updated.remove(name);
        for (Map.Entry<String, String> entry : writes.entrySet()) updated.putString(entry.getKey(), entry.getValue());
        return updated;
    }

    static String name(JsonElement value) {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isString()) {
            throw new IllegalArgumentException("Expected a saved key string");
        }
        return GameData.name(primitive.getAsString());
    }
}
