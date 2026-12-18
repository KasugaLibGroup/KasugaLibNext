package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns persistent inputs and one-shot triggers, and freezes them at a scope commit boundary.
 *
 * <p>Triggers are removed only after the snapshot that observed them commits. A failed transaction
 * can therefore retry with the same trigger still present.
 */
public final class ScopeInputStore {

    private static final ScopeInputSnapshot EMPTY = new ScopeInputSnapshot(Map.of(), Set.of());

    private final Map<InputKey<?>, Object> values = new HashMap<>();
    private final Set<InputTriggerKey> triggers = new HashSet<>();
    private final AnimationInputPort inputPort = new AnimationInputPort() {
        @Override
        public <T> void write(InputKey<T> key, T value) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            synchronized (ScopeInputStore.this) {
                values.put(key, value);
            }
        }

        @Override
        public void trigger(InputTriggerKey key) {
            Objects.requireNonNull(key, "key");
            synchronized (ScopeInputStore.this) {
                triggers.add(key);
            }
        }
    };

    /**
     * Returns the stable writer for persistent values and pending triggers.
     */
    public AnimationInputPort inputPort() {
        return inputPort;
    }

    /**
     * Copies the currently staged values and triggers for logical evaluation.
     * This does not consume triggers or deep-copy input values.
     *
     * @return the current logical input snapshot
     */
    public synchronized ScopeInputSnapshot freeze() {
        if (values.isEmpty() && triggers.isEmpty()) return EMPTY;
        return new ScopeInputSnapshot(values, triggers);
    }

    /**
     * Consumes trigger keys present in a successfully processed snapshot; persistent values stay staged.
     * A repeat of an already-pending key does not queue another occurrence.
     *
     * @param snapshot successfully processed input snapshot
     */
    public synchronized void commit(ScopeInputSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (!triggers.isEmpty()) triggers.removeIf(snapshot::triggered);
    }
}
