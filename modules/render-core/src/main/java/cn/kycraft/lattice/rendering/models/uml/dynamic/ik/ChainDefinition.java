package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 一条 base-to-tip 链及目标、solver 和策略；字段为 block/radian 定义值，构造后不变、可跨模型共享、
 * 不含 Bone，绑定后不得回改。root/target 引用是否真实存在由 {@link IkAssetDefinition} 校验。
 */
public record ChainDefinition(
        /** 单位：无。非空稳定 chain ID；不可与其他 chain 重复。 */
        String id,
        /** 单位：无。必须等于 links 首项 role；是否为骨架祖先由 binder 检查。 */
        String root,
        /** 单位：每个 joint 按 type 使用 block/radian。非空有序值；List.copyOf 后不可变且无 Bone。 */
        List<JointDefinition> links,
        /** 单位：无。已声明 effector role；定义中没有其 Bone。 */
        String effectorRole,
        /** 单位：position 为 block、orientation 为单位 quaternion。默认 identity，仅定义测量偏移。 */
        IkPose effectorOffset,
        /** 单位：joint 字段按 type 使用 block/radian。可空表示不驱动 effector 旋转；role 必须等于 effectorRole。 */
        JointDefinition terminalJoint,
        /** 单位：无。引用本资产已有 TargetDefinition.id，不持有 runtime target 状态。 */
        String targetId,
        /** 单位：容差 block/radian、步长按通道计。不可变算法设置，绑定后不回写。 */
        SolverSettings solver,
        /** 单位：无。默认 KEEP_LAST_VALID；只指定 runtime 失败策略。 */
        FailurePolicy failurePolicy,
        /** 单位：无。默认 COMPOSE；限制 owned DOF 写回，不携带姿态状态。 */
        PosePolicy posePolicy) {

    public ChainDefinition {
        id = IkValidation.requireIdentifier(id, "chain.id");
        root = IkValidation.requireIdentifier(root, "chain.root");
        links = IkValidation.copyNonNull(links, "chain.links");
        /** 单位：无。至少一个 link，保证 root 与首项校验有定义。 */
        if (links.isEmpty()) {
            throw new IllegalArgumentException("chain.links must be non-empty");
        }
        Set<String> linkRoles = new HashSet<>();
        for (JointDefinition link : links) {
            /** 单位：无。一个新链不能重复驱动同一 role；Bone 冲突仍由 binder 检查。 */
            if (!linkRoles.add(link.role())) {
                throw new IllegalArgumentException("duplicate link role: " + link.role());
            }
        }
        effectorRole = IkValidation.requireIdentifier(effectorRole, "chain.effectorRole");
        effectorOffset = effectorOffset == null ? IkPose.identity() : effectorOffset;
        targetId = IkValidation.requireIdentifier(targetId, "chain.targetId");
        solver = solver == null ? SolverSettings.calikoDefaults() : solver;
        failurePolicy = failurePolicy == null ? FailurePolicy.KEEP_LAST_VALID : failurePolicy;
        posePolicy = posePolicy == null ? PosePolicy.COMPOSE : posePolicy;
    }
}
