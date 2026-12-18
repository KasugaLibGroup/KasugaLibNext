package cn.kycraft.lattice.scripting.game;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Confined to the game thread of the owning package. */
final class ScriptHostResources {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LIMIT = 256;
    private final List<Resource> resources = new ArrayList<>();

    interface Resource extends AutoCloseable {
        boolean isClosed();
        default boolean isIn(ServerLevel level) { return false; }
        @Override void close();
    }

    void add(Resource resource) {
        prune();
        if (resources.size() >= LIMIT) {
            resource.close();
            throw new IllegalStateException("Too many live resources for the script package");
        }
        resources.add(resource);
    }

    void prune() { resources.removeIf(Resource::isClosed); }

    void closeIn(ServerLevel level) {
        resources.removeIf(resource -> {
            if (!resource.isIn(level)) return false;
            close(resource);
            return true;
        });
    }

    void close() {
        for (Resource resource : resources) close(resource);
        resources.clear();
    }

    private static void close(Resource resource) {
        try {
            resource.close();
        } catch (RuntimeException failure) {
            LOGGER.error("Could not close a script game resource", failure);
        }
    }
}
