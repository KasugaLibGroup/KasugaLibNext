package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.TransformerProvider;

public abstract class Modifier<T> {
    public abstract ModifierType<T> getType();
    public T transform(TransformerProvider provider, T originalValue) { return transform(originalValue); }
    public T transform(T originalValue) { return originalValue; }
}
