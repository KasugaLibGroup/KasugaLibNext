package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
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

/** Provides persistent, package-scoped data storage associated with game worlds. */
public final class ScriptWorldData implements ReusableScriptHandle {
    static final int MAX_VALUE_LENGTH = 16_384;
    private static final int MAX_TRANSACTION_LENGTH = 1_048_576;
    private static final int MAX_KEYS = 1024;
    private static final String OWNED_TAG = "LatticeScript";
    static final String FILE_ID = "lattice_script";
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

    /**
     * Selects the saved store for a player without looking for an online player.
     *
     * @param uuid player UUID string
     * @return reusable handle for that player's package data
     */
    @Api
    public ScriptWorldData player(String uuid) {
        game.requireOwner();
        game.runtime.server();
        return players.get(UUID.fromString(uuid), key -> new ScriptWorldData(game, key, players));
    }

    /**
     * Reads a key. Use readMany to distinguish a missing key from a stored null.
     *
     * @param key package-local key
     * @param callback completion receiving the decoded value or null
     */
    @Api
    public void get(String key, ScriptFunction callback) throws ScriptException {
        String name = GameData.name(key);
        game.runtime.server();
        game.call(callback, () -> {
            CompoundTag values = store().packages.getCompound(game.packageName);
            return values.contains(name, Tag.TAG_STRING) ? GameData.decode(values.getString(name)) : null;
        });
    }

    /**
     * Stores data and marks the store dirty without waiting for disk I/O.
     *
     * @param key package-local key
     * @param data serializable value whose encoded wrapper may contain at most 16,384 characters
     * @param callback completion receiving true when stored
     */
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

    /**
     * Removes a key and marks the store dirty only if it existed.
     *
     * @param key package-local key
     * @param callback completion receiving whether the key existed
     */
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

    /**
     * Lists the package's saved keys in sorted order.
     *
     * @param callback completion receiving the sorted key list
     */
    @Api
    public void keys(ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        game.call(callback, () -> {
            List<String> keys = new ArrayList<>(store().packages.getCompound(game.packageName).getAllKeys());
            Collections.sort(keys);
            return keys;
        });
    }

    /**
     * Reads keys in input order, including duplicates. Each result has key, exists and value;
     * missing entries have a null value.
     *
     * @param keys array of up to 1,024 keys
     * @param callback completion receiving one entry per requested key
     */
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

    /**
     * Tests all expectations against the original values before applying writes and removals. A
     * mismatch changes nothing.
     *
     * @param request object with expect, set and/or remove; expectations use key and either value or
     * missing:true
     * @param callback completion receiving false on mismatch and true on successful application,
     * including a no-op
     */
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

    /**
     * Reads this package's schema version in the selected store.
     *
     * @param callback completion receiving the version, or zero before migration
     */
    @Api
    public void version(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> store().versions.getInt(game.packageName));
    }

    /**
     * Runs forward steps and replaces the keys and version only after the entire migration succeeds.
     *
     * @param target nonnegative destination version; downgrades are not allowed
     * @param steps up to 64 steps with distinct starting versions and increasing destinations
     * @param callback completion receiving from, version and changed
     */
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

    /**
     * Snapshots the selected store, including its other packages, and requests an asynchronous file
     * write.
     *
     * @param callback completion receiving true after the write succeeds, or an error on failure
     */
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
        private static final int MAX_ACTIVE_WORKFLOWS = 256;
        private static final int MAX_COMPLETED_WORKFLOWS = 256;
        static final long MAX_WORKFLOW_REVISION = (1L << 53) - 1;
        private final CompoundTag packages;
        private final CompoundTag versions;
        private final CompoundTag workflows;
        private final CompoundTag workflowHistory;
        private final CompoundTag workflowRevisions;
        private volatile boolean retry;

        Store() { this(new CompoundTag(), new CompoundTag(), new CompoundTag(), new CompoundTag(), new CompoundTag()); }

        private Store(CompoundTag packages, CompoundTag versions, CompoundTag workflows, CompoundTag workflowHistory,
                      CompoundTag workflowRevisions) {
            this.packages = packages;
            this.versions = versions;
            this.workflows = workflows;
            this.workflowHistory = workflowHistory;
            this.workflowRevisions = workflowRevisions;
        }

        static Store load(CompoundTag tag, HolderLookup.Provider registries) {
            Store store = new Store(tag.getCompound("packages").copy(), tag.getCompound("versions").copy(),
                    tag.getCompound("workflows").copy(), tag.getCompound("workflowHistory").copy(),
                    tag.getCompound("workflowRevisions").copy());
            if (!tag.contains("workflowRevisions", Tag.TAG_COMPOUND)) store.migrateWorkflows();
            return store;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.put("packages", packages.copy());
            tag.put("versions", versions.copy());
            tag.put("workflows", workflows.copy());
            tag.put("workflowHistory", workflowHistory.copy());
            tag.put("workflowRevisions", workflowRevisions.copy());
            return tag;
        }

        private void migrateWorkflows() {
            if (workflows.isEmpty()) return;
            for (String owner : new ArrayList<>(workflows.getAllKeys())) {
                CompoundTag active = workflows.getCompound(owner);
                CompoundTag history = new CompoundTag();
                long revision = 0;
                for (String id : new ArrayList<>(active.getAllKeys())) {
                    CompoundTag entry = active.getCompound(id);
                    revision = Math.max(revision, entry.getLong("revision"));
                    if (entry.getLong("due") >= 0) continue;
                    active.remove(id);
                    history.put(id, entry);
                }
                if (active.isEmpty()) workflows.remove(owner);
                if (!history.isEmpty()) workflowHistory.put(owner, history);
                workflowRevisions.putLong(owner, revision);
            }
            setDirty();
        }

        CompoundTag workflow(String owner, String id) {
            CompoundTag active = workflows.getCompound(owner).getCompound(id);
            return active.isEmpty() ? workflowHistory.getCompound(owner).getCompound(id) : active;
        }

        boolean transitionWorkflow(String owner, String id, long expected, CompoundTag next) {
            CompoundTag active = workflows.getCompound(owner);
            CompoundTag history = workflowHistory.getCompound(owner);
            boolean alreadyActive = active.contains(id);
            CompoundTag current = (alreadyActive ? active : history).getCompound(id);
            if (current.getLong("revision") != expected) return false;
            if (!alreadyActive && active.size() >= MAX_ACTIVE_WORKFLOWS) {
                throw new IllegalStateException("Too many active workflows");
            }
            next.putLong("revision", nextWorkflowRevision(owner));
            active.put(id, next);
            workflows.put(owner, active);
            history.remove(id);
            if (history.isEmpty()) workflowHistory.remove(owner);
            setDirty();
            return true;
        }

        boolean finishWorkflow(String owner, String id, long expected) {
            CompoundTag active = workflows.getCompound(owner);
            CompoundTag current = active.getCompound(id);
            if (current.isEmpty() || current.getLong("revision") != expected) return false;
            CompoundTag finished = current.copy();
            finished.putLong("revision", nextWorkflowRevision(owner));
            finished.putLong("due", -1);
            active.remove(id);
            if (active.isEmpty()) workflows.remove(owner);
            CompoundTag history = workflowHistory.getCompound(owner);
            if (history.size() == MAX_COMPLETED_WORKFLOWS) {
                // Legacy workflows used per-ID revisions, so break ties consistently when evicting them.
                String oldest = null;
                long oldestRevision = Long.MAX_VALUE;
                for (String completedId : history.getAllKeys()) {
                    long revision = history.getCompound(completedId).getLong("revision");
                    if (oldest == null || revision < oldestRevision
                            || (revision == oldestRevision && completedId.compareTo(oldest) < 0)) {
                        oldest = completedId;
                        oldestRevision = revision;
                    }
                }
                history.remove(oldest);
            }
            history.put(id, finished);
            workflowHistory.put(owner, history);
            setDirty();
            return true;
        }

        private long nextWorkflowRevision(String owner) {
            long revision = workflowRevisions.getLong(owner);
            if (revision >= MAX_WORKFLOW_REVISION) throw new IllegalStateException("Workflow revisions exhausted");
            workflowRevisions.putLong(owner, revision + 1);
            return revision + 1;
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
