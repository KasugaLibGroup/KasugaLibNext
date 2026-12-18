package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateContext;

/**
 * Action callback resolved at runtime from a data-driven {@link Id}.
 * Generic over the owner type so a Java-side action receives a typed {@code StateContext<MyActor>} (no cast).
 */
@FunctionalInterface
public interface FsmAction<O> {

    void accept(StateContext<O> ctx);
}
