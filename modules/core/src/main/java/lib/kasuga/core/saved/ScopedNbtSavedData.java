package lib.kasuga.core.saved;

import com.mojang.datafixers.DataFixer;
import com.mojang.logging.LogUtils;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ScopedNbtSavedData<T extends SavedData> extends CustomSavedData {
    private final Path path;
    private final SavedData.Factory<T> factory;

    DimensionDataStorage dimensionDataStorage;
    private final Set<String> pendingRemove = new HashSet<>();

    public ScopedNbtSavedData(
            String basePath,
            SavedData.Factory<T> factory,
            Path path,
            HolderLookup.Provider provider,
            DataFixer fixer) {
        this.path = path.resolve(basePath);
        if (!this.path.toFile().exists()) {
            if (!this.path.toFile().mkdirs())
                throw new IllegalStateException("Cannot mkdir for NBT Saved Data: " + basePath);
        }
        this.factory = factory;
        this.dimensionDataStorage = new DimensionDataStorage(this.path.toFile(), fixer, provider);
    }

    @Override
    public void save(Path path, HolderLookup.Provider provider) {
        // NeoForge queues SavedData writes. A previously queued write must finish before
        // deletion, otherwise it can recreate the file after this save has returned.
        if (!pendingRemove.isEmpty())
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        var removals = pendingRemove.iterator();
        while (removals.hasNext()) {
            String data = removals.next();
            try {
                Files.deleteIfExists(this.path.resolve(data + ".dat"));
                removals.remove();
            } catch (IOException e) {
                // Retain the tombstone and retry on the next save.
                LogUtils.getLogger().error("Cannot remove saved data {}", data, e);
            }
        }

        this.dimensionDataStorage.save();
    }

    /** A synchronous lookup on the server thread. An unknown ID never creates a document. */
    public T get(java.util.UUID id) {
        return get(id.toString());
    }

    public T get(String key) {
        if (this.pendingRemove.contains(key)) return null;
        return this.dimensionDataStorage.get(this.factory, key);
    }

    public T computeIfAbsent(String key) {
        if (this.pendingRemove.contains(key)) {
            this.pendingRemove.remove(key);
            T data = this.factory.constructor().get();
            data.setDirty();
            this.dimensionDataStorage.set(key, data);
            return data;
        }
        return this.dimensionDataStorage.computeIfAbsent(this.factory, key);
    }

    public List<String> getAllSavedNames() {
        File[] files = this.path.toFile().listFiles();
        if (files == null) return List.of();
        ArrayList<String> list = new ArrayList<>();
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(".dat")) {
                String fileName = file.getName();
                String baseName = fileName.substring(0, fileName.length() - 4);
                if (!pendingRemove.contains(baseName)) list.add(baseName);
            }
        }
        list.sort(String::compareTo);
        return list;
    }

    public void remove(String data) {
        //noinspection DataFlowIssue
        this.dimensionDataStorage.set(data, null);
        this.pendingRemove.add(data);
    }
}
