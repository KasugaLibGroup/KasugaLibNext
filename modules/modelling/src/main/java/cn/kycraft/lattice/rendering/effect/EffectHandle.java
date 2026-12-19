package cn.kycraft.lattice.rendering.effect;

/**
 * Thread-safe lifecycle control for one managed effect instance. Use the effect's own threading
 * contract when calling methods on the instance returned by {@link #effect()}.
 *
 * @param <T> type of the managed effect
 */
public interface EffectHandle<T extends RenderEffect> {
    /**
     * Returns the underlying instance for inspection or updates.
     *
     * @return the same effect instance throughout the lifetime of this handle
     */
    T effect();

    /**
     * Checks registration in the effect runtime.
     *
     * @return whether the handle still represents an active registration, including queued additions
     */
    boolean isActive();

    /**
     * Marks the instance for removal before the next tick or render traversal.
     *
     * @return whether this call marked the registration for removal
     */
    boolean remove();
}
