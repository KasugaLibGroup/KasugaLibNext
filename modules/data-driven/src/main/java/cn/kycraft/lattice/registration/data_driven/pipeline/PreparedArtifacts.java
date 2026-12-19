package cn.kycraft.lattice.registration.data_driven.pipeline;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, typed objects compiled during preparation and reused during apply.
 *
 * <p>Artifacts must not retain open sources, worlds, GPU objects, or other live host state.
 */
public final class PreparedArtifacts {
    private static final PreparedArtifacts EMPTY = new PreparedArtifacts(Map.of());

    private final Map<Class<?>, Object> values;

    /**
     * Copies the map structure. Artifact values are not cloned; providers must
     * supply immutable values that do not depend on live host state.
     *
     * @param values artifacts indexed by their declared class key
     * @throws NullPointerException if the map, a key, or a value is null
     * @throws IllegalArgumentException if a value is not an instance of its key
     */
    public PreparedArtifacts(Map<Class<?>, ?> values) {
        Objects.requireNonNull(values, "values");
        Map<Class<?>, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<Class<?>, ?> entry : values.entrySet()) {
            Class<?> type = Objects.requireNonNull(entry.getKey(), "artifact type");
            Object value = Objects.requireNonNull(entry.getValue(), "artifact value");
            if (!type.isInstance(value)) {
                throw new IllegalArgumentException(
                        "Artifact " + value.getClass().getName() + " is not assignable to "
                                + type.getName());
            }
            if (copy.putIfAbsent(type, value) != null) {
                throw new IllegalArgumentException("Duplicate artifact type " + type.getName());
            }
        }
        this.values = Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the shared empty artifact set.
     *
     * @return an empty artifact set
     */
    public static PreparedArtifacts empty() {
        return EMPTY;
    }

    /**
     * Looks up an artifact by its exact registered class key, not by assignability.
     *
     * @param <T> artifact type
     * @param type registered class key
     * @return the stored value, or {@code null} if the key is absent
     * @throws NullPointerException if the key is null
     */
    public <T> T get(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return type.cast(values.get(type));
    }

    /**
     * Checks for an exact registered class key.
     *
     * @param type class key to check
     * @return whether the key is present
     */
    public boolean contains(Class<?> type) {
        return values.containsKey(type);
    }

    /**
     * Exposes the read-only class-to-artifact mapping.
     *
     * @return the stored mapping; artifact instances are not copied
     */
    public Map<Class<?>, Object> asMap() {
        return values;
    }
}
