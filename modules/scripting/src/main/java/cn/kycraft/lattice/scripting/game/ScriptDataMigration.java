package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

record ScriptDataMigration(int to, Map<String, String> renames, ScriptDataTransaction changes) {
    static Map<Integer, ScriptDataMigration> parse(JsonElement input) {
        if (!input.isJsonArray() || input.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected at most 64 saved data migration steps");
        }
        Map<Integer, ScriptDataMigration> migrations = new LinkedHashMap<>();
        for (JsonElement value : input.getAsJsonArray()) {
            JsonObject step = StrictResourceJson.object(value);
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(step);
            int from = options.integer("from", -1, 0, Integer.MAX_VALUE - 1);
            int to = options.integer("to", -1, 1, Integer.MAX_VALUE);
            if (from < 0 || to <= from) throw new IllegalArgumentException("Migration versions must increase");
            Map<String, String> renames = readRenames(step.remove("rename"));
            ScriptDataMigration migration = new ScriptDataMigration(to, renames, ScriptDataTransaction.parse(step));
            if (migrations.putIfAbsent(from, migration) != null) {
                throw new IllegalArgumentException("Multiple migrations start at version " + from);
            }
        }
        return Map.copyOf(migrations);
    }

    private static Map<String, String> readRenames(JsonElement value) {
        if (value == null) return Map.of();
        Map<String, String> mappings = new LinkedHashMap<>();
        Set<String> targets = new HashSet<>();
        for (Map.Entry<String, JsonElement> mapping : StrictResourceJson.object(value).entrySet()) {
            String from = GameData.name(mapping.getKey());
            String to = ScriptDataTransaction.name(mapping.getValue());
            if (!targets.add(to)) throw new IllegalArgumentException("Multiple saved keys are renamed to " + to);
            mappings.put(from, to);
        }
        return Map.copyOf(mappings);
    }

    CompoundTag apply(CompoundTag before) {
        if (!changes.matches(before)) throw new IllegalStateException("Saved data migration conditions did not match");
        CompoundTag renamed = before.copy();
        for (String source : renames.keySet()) renamed.remove(source);
        for (Map.Entry<String, String> mapping : renames.entrySet()) {
            String source = mapping.getKey();
            String destination = mapping.getValue();
            if (!before.contains(source, Tag.TAG_STRING)) continue;
            if (before.contains(destination) && !renames.containsKey(destination)) {
                throw new IllegalStateException("Cannot rename saved key over an existing value: " + destination);
            }
            renamed.putString(destination, before.getString(source));
        }
        return changes.apply(renamed);
    }
}
