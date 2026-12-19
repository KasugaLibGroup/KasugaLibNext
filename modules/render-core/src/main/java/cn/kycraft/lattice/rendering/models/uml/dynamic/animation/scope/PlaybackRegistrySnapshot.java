package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable playback graph input for time resolution, event scanning and diagnostics.
 *
 * @param instances playback instances stored in the supplied order
 */
public record PlaybackRegistrySnapshot(List<PlaybackInstanceState> instances) {

    /**
     * Copies the list and checks instance IDs for uniqueness. Parent references are
     * not validated by this constructor.
     *
     * @throws NullPointerException if the list or one of its instances is null
     * @throws IllegalArgumentException if multiple instances have the same ID
     */
    public PlaybackRegistrySnapshot {
        Objects.requireNonNull(instances, "instances");
        instances = List.copyOf(instances);
        Set<PlaybackInstanceId> ids = new HashSet<>();
        for (PlaybackInstanceState instance : instances) {
            Objects.requireNonNull(instance, "instance");
            if (!ids.add(instance.id())) {
                throw new IllegalArgumentException("duplicate playback instance id: " + instance.id());
            }
        }
    }

    /**
     * Looks up one instance in this snapshot.
     *
     * @param id instance ID to find
     * @return the matching state, or empty if it is absent
     * @throws NullPointerException if {@code id} is null
     */
    public Optional<PlaybackInstanceState> find(PlaybackInstanceId id) {
        Objects.requireNonNull(id, "id");
        return instances.stream()
                .filter(instance -> instance.id().equals(id))
                .findFirst();
    }
}
