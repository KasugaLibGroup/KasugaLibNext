package lib.kasuga.scripting.game;

import com.mojang.logging.LogUtils;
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

    void close() {
        for (Resource resource : resources) {
            try {
                resource.close();
            } catch (RuntimeException failure) {
                LOGGER.error("Could not close a script game resource", failure);
            }
        }
        resources.clear();
    }
}
