package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.TransformLimitation;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * Flushes the tick loop's pending transforms into the skeleton.
 *
 * <p>Only non-identity slots are written, so bones driven purely by a
 * {@code PoseDriver} keep their sampled locals untouched. Evaluation of the
 * hierarchy is NOT performed here — that is the IK stage's responsibility
 * ({@link IkModule}), keeping "write" and "solve" independently mountable.</p>
 */
public class SkeletonApplyModule implements ModelTickLoopModule {

    private final TransformLimitation limitation;

    public SkeletonApplyModule() {
        this(new TransformLimitation());
    }

    public SkeletonApplyModule(TransformLimitation limitation) {
        this.limitation = limitation;
    }

    @Override
    public void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime) {
        ModelInstance instance = loop.getInstance();
        if (!transforms[0].isIdentity()) {
            instance.getSkeletonInstance().transformRoot(
                    loop.processSlot(0, transforms[0], limitation));
        }

        Bone[] bones = model.getSkeleton().getBones();
        for (int i = 0; i < bones.length; i++) {
            PendingTransform pending = transforms[i + 1];
            if (pending.isIdentity()) continue;
            instance.getSkeletonInstance().transform(bones[i], loop.processSlot(i + 1, pending, limitation));
        }
    }

    @Override
    public void destroy(Model model) {}
}
