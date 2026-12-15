package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.core.Modifier;

@FunctionalInterface
public interface IModifierConfigure<S> {
    S configure(Modifier<?> modifier);
}
