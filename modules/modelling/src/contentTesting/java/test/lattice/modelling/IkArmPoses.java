package test.lattice.modelling;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * Demo pose table for the IK arm block. Offsets are in blocks relative to the model origin, which
 * sits at the block center on x/z ({@code pos.x + 0.5, pos.y, pos.z + 0.5}); the model faces +Z.
 *
 * <p>Pure JOML on purpose: both the block entity (world targets) and the pure-JVM pose test read
 * the exact same table.
 */
public final class IkArmPoses {

    public static final List<Pose> POSES = List.of(
            new Pose("authored", new Vector3f(-0.18f, 2.60f, 1.19f), null),
            new Pose("forward", new Vector3f(0.00f, 2.00f, 3.00f), null),
            new Pose("left", new Vector3f(-1.80f, 2.00f, 1.00f), null),
            new Pose("right", new Vector3f(1.80f, 2.00f, 1.00f), null),
            new Pose("raised", new Vector3f(0.00f, 3.40f, 0.80f), null),
            new Pose("twist", new Vector3f(0.50f, 2.40f, 1.80f),
                    new Quaternionf().rotateY((float) Math.PI / 2f))
    );

    private IkArmPoses() {}

    public record Pose(String label, Vector3f offset, @Nullable Quaternionf orientation) {

        public Pose {
            offset = new Vector3f(offset);
            orientation = orientation == null ? null : new Quaternionf(orientation).normalize();
        }

        /** Target pose in solve space for an origin (block center); orientation is identity when unset. */
        public IkPose poseAt(float originX, float originY, float originZ) {
            return new IkPose(new Vector3f(originX + offset.x, originY + offset.y, originZ + offset.z),
                    orientation == null ? new Quaternionf() : new Quaternionf(orientation));
        }

        /** Persistent target for this pose: position-only unless an orientation was authored. */
        public IkTargetInput targetAt(float originX, float originY, float originZ) {
            return new IkTargetInput(poseAt(originX, originY, originZ),
                    orientation == null
                            ? new IkTaskMask(true, true, true, false, false, false)
                            : new IkTaskMask(true, true, true, true, true, true),
                    orientation == null ? new IkTaskWeights(1f, 0f) : new IkTaskWeights(1f, 1f));
        }
    }
}
