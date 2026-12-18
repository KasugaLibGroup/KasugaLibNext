package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/** Narrow write port used by platform adapters and scripts to feed a scope. */
public interface AnimationInputPort {

    /**
     * Stages a non-null value for the next logical input snapshot.
     * A later write to the same key replaces the earlier value.
     *
     * @param <T> value type
     * @param key logical input key
     * @param value value to stage
     */
    <T> void write(InputKey<T> key, T value);

    /**
     * Stages a one-shot trigger for logical evaluation. Repeated signals for the same
     * key before it is consumed are not counted separately.
     *
     * @param key trigger to mark pending
     */
    void trigger(InputTriggerKey key);

    /**
     * Writes the supplied value after checking that it is non-null.
     * Despite its name this method does not skip null values or look up the key first.
     *
     * @param <T> value type
     * @param key logical input key
     * @param value non-null value to stage
     * @throws NullPointerException if the value is null
     */
    default <T> void writeIfPresent(InputKey<T> key, T value) {
        Objects.requireNonNull(value, "value");
        write(key, value);
    }
}
