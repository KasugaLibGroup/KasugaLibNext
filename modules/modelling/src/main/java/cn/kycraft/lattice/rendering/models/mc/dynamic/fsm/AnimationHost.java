package cn.kycraft.lattice.rendering.models.mc.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.sync.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function.*;

/**
 * Marker owners implement to expose their {@link StateMachine} via a NeoForge capability.
 * A block entity or entity implements this and returns its (typed) machine; the cap provider unwraps it.
 */
public interface AnimationHost {
    StateMachine<?> machine();
}
