package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Immutable input and trigger state read by controllers during one logical step. */
public final class ScopeInputSnapshot {

    private final Map<InputKey<?>, Object> values;
    private final Set<InputTriggerKey> triggers;

    ScopeInputSnapshot(Map<InputKey<?>, Object> values, Set<InputTriggerKey> triggers) {
        this.values = Map.copyOf(values);
        this.triggers = Set.copyOf(triggers);
    }

    /**
     * Reads a captured input as the type declared by its key.
     *
     * @param <T> type declared by the key
     * @param key typed input key
     * @return the captured value, or empty if the key is absent
     */
    public <T> Optional<T> value(InputKey<T> key) {
        Object value = values.get(key);
        return value == null ? Optional.empty() : Optional.of(key.type().cast(value));
    }

    /**
     * Tests whether a trigger was captured for this step.
     *
     * @param key trigger key
     * @return whether the snapshot contains the trigger
     */
    public boolean triggered(InputTriggerKey key) {
        return triggers.contains(key);
    }
}
