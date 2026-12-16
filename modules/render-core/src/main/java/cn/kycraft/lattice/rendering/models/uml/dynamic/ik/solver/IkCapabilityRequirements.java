package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;

/**
 * 从链定义与当前任务推导所需的 {@link IkCapability}。binder 和 runtime 共用同一推导，
 * 避免绑定与运行时对“支持什么”给出不同答案。缺少任一所需能力都必须显式拒绝。
 */
public final class IkCapabilityRequirements {

    private IkCapabilityRequirements() {
    }

    /** 单位：无。链形态 + 定义目标的完整需求（binding 阶段使用）。 */
    public static Set<IkCapability> forChainTarget(ChainDefinition chain, TargetDefinition target) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        required.addAll(forChain(chain));
        required.addAll(forTask(target.mode(), target.mask(), target.weights()));
        return required;
    }

    /** 单位：无。链形态 + 运行时输入 mask/weights 的需求（mutator/evaluate 阶段使用）。 */
    public static Set<IkCapability> forChainInput(ChainDefinition chain, IkTaskMask mask, IkTaskWeights weights) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        required.addAll(forChain(chain));
        required.addAll(forInput(mask, weights));
        return required;
    }

    /** 单位：无。只根据 mask/weights 推导任务能力。 */
    public static Set<IkCapability> forInput(IkTaskMask mask, IkTaskWeights weights) {
        return forTask(null, mask, weights);
    }

    /** 单位：无。链形态（joint/terminal/offset/reference/frame）的完整需求。 */
    public static Set<IkCapability> forChain(ChainDefinition chain) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        for (JointDefinition link : chain.links()) {
            addJoint(required, link);
        }
        if (chain.terminalJoint() != null) {
            required.add(IkCapability.TERMINAL_JOINT);
            addJoint(required, chain.terminalJoint());
        }
        if (!isIdentity(chain.effectorOffset())) {
            required.add(IkCapability.EFFECTOR_OFFSET);
        }
        return required;
    }

    private static EnumSet<IkCapability> forTask(TargetMode mode, IkTaskMask mask, IkTaskWeights weights) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        if (mode == TargetMode.LEGACY_DIRECTION) {
            required.add(IkCapability.LEGACY_DIRECTION);
        }
        boolean positionActive = weights.position() > 0f && (mask.px() || mask.py() || mask.pz());
        boolean orientationActive = weights.orientation() > 0f && (mask.rx() || mask.ry() || mask.rz());
        if (positionActive) {
            required.add(IkCapability.POSITION);
            if (!mask.px() || !mask.py() || !mask.pz()) {
                required.add(IkCapability.PARTIAL_POSITION_MASK);
            }
        }
        if (orientationActive) {
            required.add(IkCapability.COUPLED_POSE);
        }
        return required;
    }

    private static void addJoint(EnumSet<IkCapability> required, JointDefinition joint) {
        if (joint.dof() != null) {
            required.add(IkCapability.PER_AXIS_DOF);
            var dof = joint.resolveDof();
            if (dof.rotationCount() > 0) {
                required.add(dof.rotationCount() == 1 ? IkCapability.HINGE : IkCapability.SPHERICAL);
            }
            if (dof.translationCount() > 0) { required.add(IkCapability.TRANSLATION); }
            if (dof.activeCount() == 0) { required.add(IkCapability.FIXED_JOINT); }
        } else {
            required.add(switch (joint.type()) {
                case FREE_ROTATION -> IkCapability.FREE_ROTATION;
                case FIXED -> IkCapability.FIXED_JOINT;
                case LEGACY_EULER -> IkCapability.LEGACY_EULER;
                case LEGACY_HINGE -> IkCapability.LEGACY_HINGE;
                case LEGACY_ROTOR -> IkCapability.LEGACY_ROTOR;
                case HINGE -> IkCapability.HINGE;
                case ROTOR -> IkCapability.ROTOR;
                case SWING_TWIST -> IkCapability.SWING_TWIST;
                case PRISMATIC -> IkCapability.PRISMATIC;
            });
        }
        if (joint.resolveDof().translationCount() > 0) { required.add(IkCapability.TRANSLATION); }
        if (joint.reference() != JointReference.INPUT) {
            required.add(IkCapability.BIND_REFERENCE);
        }
        if (!isIdentity(joint.frameOrientation())) {
            required.add(IkCapability.JOINT_FRAME);
        }
    }

    private static boolean isIdentity(IkPose pose) {
        Vector3f position = pose.position();
        Quaternionf orientation = pose.orientation();
        return position.x == 0f && position.y == 0f && position.z == 0f
                && isIdentity(orientation);
    }

    private static boolean isIdentity(Quaternionf quaternion) {
        return quaternion.x == 0f && quaternion.y == 0f && quaternion.z == 0f
                && Math.abs(quaternion.w) == 1f;
    }
}
