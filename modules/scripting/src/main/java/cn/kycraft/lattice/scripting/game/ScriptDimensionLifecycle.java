package cn.kycraft.lattice.scripting.game;

import it.unimi.dsi.fastutil.longs.LongIterator;
import cn.kycraft.lattice.mixins.MinecraftServerAccess;
import cn.kycraft.lattice.scripting.mixins.DimensionBorderDelegateAccess;
import cn.kycraft.lattice.scripting.mixins.DimensionWorldBorderAccess;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

/** Runs dimension changes at the end of a server tick, outside the level and player tick loops. */
final class ScriptDimensionLifecycle {
    private ScriptDimensionLifecycle() {}

    @SuppressWarnings("deprecation")
    static void load(ScriptGameRuntime runtime, ResourceKey<Level> key) {
        MinecraftServer server = runtime.server();
        if (server.getLevel(key) != null) return;
        LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(key.location());
        if (stem == null) throw new IllegalArgumentException("Unknown dimension: " + key.location());

        ServerLevel overworld = server.overworld();
        WorldData data = server.getWorldData();
        ServerLevel level = new ServerLevel(server, Util.backgroundExecutor(),
                ((MinecraftServerAccess) server).getStorageSource(), new DerivedLevelData(data, data.overworldData()),
                key, stem, LoggerChunkProgressListener.createCompleted(), data.isDebugWorld(),
                BiomeManager.obfuscateSeed(data.worldGenOptions().seed()), List.of(), false, overworld.getRandomSequences());
        WorldBorder border = overworld.getWorldBorder();
        try {
            level.getChunkSource().setSpawnSettings(server.isSpawningMonsters(), server.isSpawningAnimals());
            level.getWorldBorder().applySettings(border.createSettings());
            border.addListener(new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder()));
            server.forgeGetWorldMap().put(key, level);
            server.markWorldsDirty();
            NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
            restoreForcedChunks(level);
        } catch (RuntimeException failure) {
            // Keep any level that a load listener has already populated with players.
            if (level.players().isEmpty()) {
                try {
                    retire(runtime, level);
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    static boolean unload(ScriptGameRuntime runtime, ResourceKey<Level> key) {
        if (key == Level.OVERWORLD) throw new IllegalArgumentException("The overworld cannot be unloaded");
        ServerLevel level = runtime.server().getLevel(key);
        if (level == null) return false;
        requireEmpty(level);
        level.save(null, true, false);
        requireEmpty(level);
        retire(runtime, level);
        return true;
    }

    private static void requireEmpty(ServerLevel level) {
        if (!level.players().isEmpty()) {
            throw new IllegalStateException("Players are still in dimension: " + level.dimension().location());
        }
    }

    @SuppressWarnings("deprecation")
    private static void retire(ScriptGameRuntime runtime, ServerLevel level) {
        MinecraftServer server = runtime.server();
        server.forgeGetWorldMap().remove(level.dimension(), level);
        server.markWorldsDirty();
        WorldBorder overworld = server.overworld().getWorldBorder();
        for (BorderChangeListener listener : ((DimensionWorldBorderAccess) overworld).lattice$getListeners()) {
            if (listener instanceof DimensionBorderDelegateAccess delegate && delegate.lattice$getTarget() == level.getWorldBorder()) {
                overworld.removeListener(listener);
            }
        }
        try (level) {
            runtime.worldRetired(level);
            drainChunks(level.getChunkSource());
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not close dimension: " + level.dimension().location(), failure);
        }
    }

    private static void drainChunks(ServerChunkCache chunks) {
        // Match the native shutdown's ticket removal and unload processing while keeping
        // this retired level out of the server's global chunk task loop.
        while (chunks.chunkMap.hasWork()) {
            chunks.removeTicketsOnClosing();
            chunks.tick(() -> true, false);
            if (!chunks.pollTask()) LockSupport.parkNanos(100_000L);
        }
    }

    private static void restoreForcedChunks(ServerLevel level) {
        ForcedChunksSavedData data = level.getDataStorage().get(ForcedChunksSavedData.factory(), "chunks");
        if (data == null) return;
        LongIterator chunks = data.getChunks().iterator();
        while (chunks.hasNext()) {
            level.getChunkSource().updateChunkForced(new ChunkPos(chunks.nextLong()), true);
        }
        ForcedChunkManager.reinstatePersistentChunks(level, data);
    }
}
