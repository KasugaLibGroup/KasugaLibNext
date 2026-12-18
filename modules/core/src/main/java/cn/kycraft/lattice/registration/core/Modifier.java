package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.TransformerProvider;

/**
 * One transform in a reusable registration modification channel.
 *
 * <p>A modifier is identified by its {@link ModifierType} and transforms a value inherited from
 * the parent registration. Modifiers are applied from the root toward the leaf.</p>
 *
 * @param <T> the value type transformed by this modifier
 */
public abstract class Modifier<T> {
    /**
     * Returns the channel this modifier belongs to.
     *
     * @return the modifier type
     */
    public abstract ModifierType<T> getType();

    /**
     * Applies this modifier with access to the owning provider.
     *
     * @param provider the registration being configured
     * @param originalValue the inherited value
     * @return the transformed value
     */
    public T transform(TransformerProvider provider, T originalValue) { return transform(originalValue); }

    /**
     * Applies this modifier to a value.
     *
     * @param originalValue the inherited value
     * @return the transformed value
     */
    public T transform(T originalValue) { return originalValue; }
}
