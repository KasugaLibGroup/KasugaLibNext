package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;

public interface Animator {
    void animate(PendingTransform[] transforms, float deltaTime);
}
