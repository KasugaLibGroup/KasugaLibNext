package lib.kasuga.scripting.game;

import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import lib.kasuga.core.resource.routing.StrictResourceJson;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.IOUtilities;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptWorldData implements ReusableScriptHandle {
    static final int MAX_VALUE_LENGTH = 16_384;
    private static final int MAX_TRANSACTION_LENGTH = 1_048_576;
    private static final int MAX_KEYS = 1024;
    private static final String OWNED_TAG = "KasugaScript";
    static final String FILE_ID = "kasuga_script";
    private static final SavedData.Factory<Store> FACTORY = new SavedData.Factory<>(Store::new, Store::load);

    private final ScriptGame game;
    private final @Nullable UUID player;
    private final GameHandles<UUID, ScriptWorldData> players;

    ScriptWorldData(ScriptGame game) { this(game, null, new GameHandles<>()); }

    private ScriptWorldData(ScriptGame game, @Nullable UUID player, GameHandles<UUID, ScriptWorldData> players) {
        this.game = game;
        this.player = player;
        this.players = players;
    }

    @Api
    public ScriptWorldData player(String uuid) {
        game.requireOwner();
        game.runtime.server();
        return players.get(UUID.fromString(uuid), key -> new ScriptWorldData(game, key, players));
    }

    @Api
    public void get(String key, ScriptFunction callback) throws ScriptException {
        String name = GameData.name(key);
        game.runtime.server();
        game.call(callback, () -> {
            CompoundTag values = store().packages.getCompound(game.packageName);
            return values.contains(name, Tag.TAG_STRING) ? GameData.decode(values.getString(name)) : null;
        });
    }

    @Api
    public void set(String key, ScriptValue data, ScriptFunction callback) throws ScriptException {
        String name = GameData.name(key);
        game.runtime.server();
        String value = GameData.encode(data, MAX_VALUE_LENGTH);
        game.call(callback, () -> {
            Store store = store();
            CompoundTag values = store.packages.getCompound(game.packageName);
            if (!values.contains(name) && values.size() >= MAX_KEYS) throw new IllegalStateException("Too many saved keys");
            values.putString(name, value);
            store.packages.put(game.packageName, values);
            store.setDirty();
            return true;
        });
    }

    @Api
    public void remove(String key, ScriptFunction callback) throws ScriptException {
        String name = GameData.name(key);
        game.runtime.server();
        game.call(callback, () -> {
            Store store = store();
            CompoundTag values = store.packages.getCompound(game.packageName);
            if (!values.contains(name)) return false;
            values.remove(name);
            if (values.isEmpty()) store.packages.remove(game.packageName);
            store.setDirty();
            return true;
        });
    }

    @Api
    public void keys(ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        game.call(callback, () -> {
            List<String> keys = new ArrayList<>(store().packages.getCompound(game.packageName).getAllKeys());
            Collections.sort(keys);
            return keys;
        });
    }

    @Api
    public void readMany(ScriptValue keys, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        JsonElement input = GameData.json(keys, MAX_TRANSACTION_LENGTH);
        if (!input.isJsonArray() || input.getAsJsonArray().size() > MAX_KEYS) {
            throw new IllegalArgumentException("Expected an array of up to " + MAX_KEYS + " saved keys");
        }
        List<String> names = new ArrayList<>();
        for (JsonElement name : input.getAsJsonArray()) names.add(ScriptDataTransaction.name(name));
        game.call(callback, () -> {
            CompoundTag values = store().packages.getCompound(game.packageName);
            List<Map<String, Object>> entries = new ArrayList<>(names.size());
            for (String name : names) {
                boolean exists = values.contains(name, Tag.TAG_STRING);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("key", name);
                entry.put("exists", exists);
                entry.put("value", exists ? GameData.decode(values.getString(name)) : null);
                entries.add(entry);
            }
            return entries;
        });
    }

    @Api
    public void transaction(ScriptValue request, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        ScriptDataTransaction transaction = ScriptDataTransaction.parse(StrictResourceJson.object(
                GameData.json(request, MAX_TRANSACTION_LENGTH)));
        game.call(callback, () -> {
            Store store = store();
            CompoundTag values = store.packages.getCompound(game.packageName);
            if (!transaction.matches(values)) return false;
            CompoundTag updated = transaction.apply(values);
            if (updated.size() > MAX_KEYS) throw new IllegalStateException("Too many saved keys");
            if (!updated.equals(values)) {
                if (updated.isEmpty()) store.packages.remove(game.packageName);
                else store.packages.put(game.packageName, updated);
                store.setDirty();
            }
            return true;
        });
    }

    @Api
    public void version(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> store().versions.getInt(game.packageName));
    }

    @Api
    public void migrate(int target, ScriptValue steps, ScriptFunction callback) throws ScriptException {
        if (target < 0) throw new IllegalArgumentException("Saved data version must be nonnegative");
        Map<Integer, ScriptDataMigration> migrations = ScriptDataMigration.parse(GameData.json(steps, MAX_TRANSACTION_LENGTH));
        game.call(callback, () -> {
            Store store = store();
            int before = store.versions.getInt(game.packageName);
            if (before > target) throw new IllegalStateException("Saved data already uses newer version " + before);
            if (before == target) return Map.of("from", before, "version", target, "changed", false);
            CompoundTag values = store.packages.getCompound(game.packageName);
            int version = before;
            while (version < target) {
                ScriptDataMigration step = migrations.get(version);
                if (step == null || step.to() > target) {
                    throw new IllegalStateException("No saved data migration from version " + version + " to " + target);
                }
                values = step.apply(values);
                version = step.to();
            }
            if (values.size() > MAX_KEYS) throw new IllegalStateException("Too many saved keys after migration");
            if (values.isEmpty()) store.packages.remove(game.packageName);
            else store.packages.put(game.packageName, values);
            store.versions.putInt(game.packageName, version);
            store.setDirty();
            return Map.of("from", before, "version", version, "changed", true);
        });
    }

    @Api
    public void flush(ScriptFunction callback) throws ScriptException {
        game.schedule(callback, completion -> {
            ServerLevel level = game.runtime.server().overworld();
            if (level == null) throw new IllegalStateException("Server world is not ready");
            File target = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data").resolve(fileId() + ".dat").toFile();
            store().writeFile(target, level.registryAccess(), completion);
        });
    }

    Store store() {
        ServerLevel level = game.runtime.server().overworld();
        if (level == null) throw new IllegalStateException("Server world is not ready");
        return level.getDataStorage().computeIfAbsent(FACTORY, fileId());
    }

    private String fileId() { return player == null ? FILE_ID : FILE_ID + "_player_" + player; }

    static Object read(CompoundTag parent, String name) {
        CompoundTag data = parent.getCompound(OWNED_TAG);
        return data.contains(name, Tag.TAG_STRING) ? GameData.decode(data.getString(name)) : null;
    }

    static void write(CompoundTag parent, String name, String encoded) {
        CompoundTag data = parent.getCompound(OWNED_TAG);
        data.putString(name, encoded);
        parent.put(OWNED_TAG, data);
    }

    static final class Store extends SavedData {
        private static final Logger LOGGER = LogUtils.getLogger();
        private final CompoundTag packages;
        private final CompoundTag versions;
        private final CompoundTag workflows;
        private volatile boolean retry;

        Store() { this(new CompoundTag(), new CompoundTag(), new CompoundTag()); }
        private Store(CompoundTag packages, CompoundTag versions, CompoundTag workflows) {
            this.packages = packages;
            this.versions = versions;
            this.workflows = workflows;
        }

        static Store load(CompoundTag tag, HolderLookup.Provider registries) {
            return new Store(tag.getCompound("packages").copy(), tag.getCompound("versions").copy(),
                    tag.getCompound("workflows").copy());
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.put("packages", packages.copy());
            tag.put("versions", versions.copy());
            tag.put("workflows", workflows.copy());
            return tag;
        }

        CompoundTag workflow(String owner, String id) {
            return workflows.getCompound(owner).getCompound(id);
        }

        boolean transitionWorkflow(String owner, String id, long expected, CompoundTag next) {
            CompoundTag packageWorkflows = workflows.getCompound(owner);
            if (packageWorkflows.getCompound(id).getLong("revision") != expected) return false;
            if (expected == 0 && packageWorkflows.size() >= 256) throw new IllegalStateException("Too many saved workflows");
            packageWorkflows.put(id, next);
            workflows.put(owner, packageWorkflows);
            setDirty();
            return true;
        }

        @Override
        public void save(File file, HolderLookup.Provider registries) {
            if (isDirty() || retry) writeFile(file, registries, null);
        }

        void writeFile(File file, HolderLookup.Provider registries, @Nullable ScriptGame.Callback completion) {
            CompoundTag snapshot = new CompoundTag();
            snapshot.put("data", save(new CompoundTag(), registries));
            NbtUtils.addCurrentDataVersion(snapshot);
            setDirty(false);
            IOUtilities.withIOWorker(() -> {
                try {
                    IOUtilities.writeNbtCompressed(snapshot, file.toPath());
                    retry = false;
                } catch (IOException | RuntimeException failure) {
                    retry = true;
                    LOGGER.error("Could not write script data {}", file, failure);
                    if (completion != null) completion.complete(null, "Could not write script data: " + failure.getMessage());
                    return;
                }
                if (completion != null) completion.complete(true, null);
            });
        }
    }
}
