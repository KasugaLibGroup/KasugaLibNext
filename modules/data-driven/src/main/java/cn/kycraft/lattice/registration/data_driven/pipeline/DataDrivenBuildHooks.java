package cn.kycraft.lattice.registration.data_driven.pipeline;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide, host-owned finalizers for multi-source data-driven builds.
 */
public final class DataDrivenBuildHooks {
    private static final Map<String, List<BuildFinalizer>> FINALIZERS =
            new ConcurrentHashMap<>();

    /**
     * Appends a process-wide finalizer for the exact host ID. Registering the same
     * callback twice adds two entries. Existing snapshots do not change.
     *
     * @param hostModId host mod ID used to scope the callback
     * @param finalizer callback to append
     * @throws IllegalArgumentException if the host ID is null or blank
     * @throws NullPointerException if the callback is null
     */
    public static void registerFinalizer(String hostModId, BuildFinalizer finalizer) {
        String host = requireHost(hostModId);
        Objects.requireNonNull(finalizer, "finalizer");
        FINALIZERS.computeIfAbsent(host, ignored -> new CopyOnWriteArrayList<>())
                .add(finalizer);
    }

    /**
     * Takes a snapshot of the finalizers registered for this host.
     *
     * @param hostModId host mod ID to look up
     * @return an unmodifiable list in registration order, or an empty list
     * @throws IllegalArgumentException if the host ID is null or blank
     */
    public static List<BuildFinalizer> finalizersFor(String hostModId) {
        return List.copyOf(FINALIZERS.getOrDefault(requireHost(hostModId), List.of()));
    }

    private static String requireHost(String hostModId) {
        if (hostModId == null || hostModId.isBlank()) {
            throw new IllegalArgumentException("hostModId must not be blank");
        }
        return hostModId;
    }

    private DataDrivenBuildHooks() {
    }
}
