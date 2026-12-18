package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.Reg;

import java.util.function.Supplier;

/** Helpers for building inherited scope modifiers such as creative tabs and self references. */
public class ScopeHelper {
    /**
     * Creates a modifier that replaces the inherited value with a supplied value.
     *
     * @param effect the channel to populate
     * @param value the lazy value provider
     * @param <T> the scope value type
     * @return the modifier
     */
    public static <T> Modifier<T> effect(ModifierType<T> effect, Supplier<T> value) {
        return new Modifier<T>() {
            @Override
            public ModifierType<T> getType() {
                return effect;
            }

            @Override
            public T transform(T originalValue) {
                return value.get();
            }
        };
    }

    /**
     * Resolves the inherited value of a scope channel.
     *
     * @param self the registration whose ancestor chain is evaluated
     * @param effect the scope channel
     * @param <T> the scope value type
     * @return the resolved value, or {@code null} when no ancestor provides one
     */
    public static <T> T get(Reg<?, ?> self, ModifierType<T> effect) {
        return self.transform(effect, null);
    }
}
