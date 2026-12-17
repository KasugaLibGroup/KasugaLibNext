package cn.kycraft.lattice.inject.auto_configure;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Injects a per-dimension {@link SavedData} store owned by the running server.
 *
 * <p>An {@code Impl} is created by {@code SavedFactory} from the concrete {@link SavedData}
 * subtype. It tracks the active {@link MinecraftServer} through lifecycle events and resolves
 * the dimension's data storage lazily on first access. The object survives server restarts via
 * the normal saved-data mechanism; the injected handle only caches the live server reference.</p>
 *
 * @param <T> the saved-data type
 */
public interface Saved<T extends SavedData> {
    /** Runtime handle that binds a saved-data factory to the current server lifecycle. */
    public class Impl<T extends SavedData> implements Saved<T> {
        private final SavedData.Factory<T> factory;
        private MinecraftServer server;
        private final String name;

        private Map<ResourceKey<Level>, T> dataMap = new HashMap<>();

        public Impl(String name, SavedData.Factory<T> factory) {
            this.name = name;
            this.factory = factory;
        }

        /**
         * Returns the store for a dimension, creating it on first use.
         *
         * @param dimension the target dimension key
         * @throws IllegalStateException if no server is loaded yet
         * @throws IllegalArgumentException if the dimension is not registered
         */
        public T get(ResourceKey<Level> dimension) {
            if(server == null) {
                throw new IllegalStateException("The level is not loaded yet.");
            }
            return dataMap.computeIfAbsent(dimension, (dim)->{
                ServerLevel level = server.getLevel(dim);
                if(level == null) {
                    throw new IllegalArgumentException("The dimension " + dim + " is not loaded.");
                }
                return level.getDataStorage().computeIfAbsent(factory, name);
            });
        }


        /** Binds this handle to a server instance. */
        public void onLoad(MinecraftServer server) {
            onUnload();
            this.server = server;
        }

        /** Clears cached dimension stores when the server stops. */
        public void onUnload() {
            this.server = null;
            this.dataMap.clear();
        }

        /** Binds this handle when the server finishes starting. */
        public void onServerStart(ServerStartedEvent startedEvent) {
            this.onLoad(startedEvent.getServer());
        }

        /** Clears cached stores when the server stops. */
        public void onServerStop(ServerStoppingEvent event) {
            this.onUnload();
        }

        /** Returns the overworld store. */
        @Override
        public T get() {
            return get(Level.OVERWORLD);
        }
    }

    T get();

    /** Returns the store for one dimension. */
    T get(ResourceKey<Level> levelResourceKey);

    /** Binds this handle to the running server. */
    public void onLoad(MinecraftServer server);
}
