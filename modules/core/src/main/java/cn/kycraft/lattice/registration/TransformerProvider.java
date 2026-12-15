package cn.kycraft.lattice.registration;

import cn.kycraft.lattice.registration.core.ModifierType;

public interface TransformerProvider {
    public <L> L transform(ModifierType<L> modifierType, L element);
}
