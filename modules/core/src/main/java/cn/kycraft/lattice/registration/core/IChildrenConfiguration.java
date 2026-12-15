package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.Reg;

public interface IChildrenConfiguration<S> {
    S self();

    S addChild(Reg<?, ?> child);

    Iterable<Reg<?, ?>> getChildren();
}
