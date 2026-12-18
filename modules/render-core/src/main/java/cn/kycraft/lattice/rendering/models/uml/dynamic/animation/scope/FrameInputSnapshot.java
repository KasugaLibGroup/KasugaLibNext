package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable, type-keyed set of values for one render frame.
 */
public final class FrameInputSnapshot {

    private static final FrameInputSnapshot EMPTY = new FrameInputSnapshot(Map.of());

    private final Map<FrameInputKey<?>, Object> values;

    private FrameInputSnapshot(Map<FrameInputKey<?>, Object> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Returns the shared empty frame input snapshot.
     */
    public static FrameInputSnapshot empty() {
        return EMPTY;
    }

    /**
     * Returns a new snapshot with the supplied value inserted or replaced. The map is copied;
     * the stored values themselves are not copied.
     *
     * @param <T> value type
     * @param key typed frame input key
     * @param value non-null value of the key's type
     * @return a new snapshot, leaving this snapshot unchanged
     * @throws ClassCastException if the value does not match the key's runtime type
     */
    public <T> FrameInputSnapshot with(FrameInputKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        key.type().cast(value);
        Map<FrameInputKey<?>, Object> updated = new LinkedHashMap<>(values);
        updated.put(key, value);
        return new FrameInputSnapshot(updated);
    }

    /**
     * Looks up a value using both the key ID and runtime type.
     *
     * @param <T> value type
     * @param key typed frame input key
     * @return the stored value, or an empty optional when absent
     */
    public <T> Optional<T> value(FrameInputKey<T> key) {
        Objects.requireNonNull(key, "key");
        Object value = values.get(key);
        return value == null ? Optional.empty() : Optional.of(key.type().cast(value));
    }
}
