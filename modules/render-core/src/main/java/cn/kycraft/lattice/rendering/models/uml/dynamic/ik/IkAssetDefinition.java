package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 跨模型共享的 IK 资产完整定义。几何单位为 block、角度为 radian；引用在本 record 内自洽，
 * 构造后不可变。生命周期不依赖 Skeleton，不含 Bone；绑定后不得回头修改本定义，也不得用
 * 绑定结果代替它。构造器只校验不依赖 Skeleton 的自洽性，骨骼归属与实际段长交给 binder。
 */
public record IkAssetDefinition(
        /** 单位：无。恒为受支持的 schema 版本 1；构造后不可变，可跨模型共享，不含 Bone。 */
        int formatVersion,
        /** 单位：无。非空且无空白项、无重复项；是唯一 role 集合，构造后不可变且可跨模型共享。 */
        List<String> roles,
        /** 单位：子字段位置为 block、角度为 radian。非空且 chain ID 唯一；只含定义不含 Bone。 */
        List<ChainDefinition> chains,
        /** 单位：offset/pose 位置为 block、角度为 radian。target ID 唯一；缺省空集合，无实例输入。 */
        List<TargetDefinition> targets,
        /** 单位：tolerance 为 block。diamond ID 唯一且只引用已有 chain；缺省空集合，不含 Bone。 */
        List<DiamondDefinition> diamonds) {

    public IkAssetDefinition {
        /** 单位：无。仅 schema 1 有完整定义；解析入口将未知版本映射为 UNSUPPORTED_VERSION。 */
        if (formatVersion != 1) {
            throw new IllegalArgumentException("unsupported formatVersion: " + formatVersion);
        }
        roles = IkValidation.copyIdentifiers(roles, "roles");
        chains = IkValidation.copyNonNull(chains, "chains");
        targets = targets == null ? List.of() : IkValidation.copyNonNull(targets, "targets");
        diamonds = diamonds == null ? List.of() : IkValidation.copyNonNull(diamonds, "diamonds");
        /** 单位：无。至少有一个 role 和一条 chain，避免空资产伪装成成功 rig。 */
        if (roles.isEmpty() || chains.isEmpty()) {
            throw new IllegalArgumentException("roles and chains must be non-empty");
        }

        Set<String> roleSet = new HashSet<>(roles);
        Set<String> targetIds = new HashSet<>();
        for (TargetDefinition target : targets) {
            /** 单位：无。target ID 必须在资产内唯一，避免引用有多义。 */
            if (!targetIds.add(target.id())) {
                throw new IllegalArgumentException("duplicate target id: " + target.id());
            }
            /** 单位：无。BONE source role 必须已声明，禁止隐式模型名或路径引用。 */
            if (target.sourceKind() == SourceKind.BONE && !roleSet.contains(target.sourceRole())) {
                throw new IllegalArgumentException("undeclared target source role: " + target.sourceRole());
            }
        }
        Set<String> chainIds = new HashSet<>();
        for (ChainDefinition chain : chains) {
            /** 单位：无。chain ID 唯一，供本资产内稳定引用。 */
            if (!chainIds.add(chain.id())) {
                throw new IllegalArgumentException("duplicate chain id: " + chain.id());
            }
            /** 单位：无。root 必须已声明。 */
            if (!roleSet.contains(chain.root())) {
                throw new IllegalArgumentException("undeclared root role: " + chain.root());
            }
            /** 单位：无。root 必须等于首 link role，canonical 顺序固定为 base 到 tip。 */
            if (!chain.root().equals(chain.links().get(0).role())) {
                throw new IllegalArgumentException("chain root must equal first link role: " + chain.id());
            }
            for (JointDefinition link : chain.links()) {
                /** 单位：无。每个 link role 必须已声明；实际 Bone 对应关系留给 binder。 */
                if (!roleSet.contains(link.role())) {
                    throw new IllegalArgumentException("undeclared link role: " + link.role());
                }
            }
            /** 单位：无。effector role 必须已声明，不是末 link 的隐式别名。 */
            if (!roleSet.contains(chain.effectorRole())) {
                throw new IllegalArgumentException("undeclared effector role: " + chain.effectorRole());
            }
            /** 单位：无。terminal joint 如存在必须属于 effector role。 */
            if (chain.terminalJoint() != null && !chain.effectorRole().equals(chain.terminalJoint().role())) {
                throw new IllegalArgumentException("terminalJoint role must equal effectorRole: " + chain.id());
            }
            /** 单位：无。chain 必须引用已定义 target。 */
            if (!targetIds.contains(chain.targetId())) {
                throw new IllegalArgumentException("unknown target id: " + chain.targetId());
            }
        }
        Set<String> diamondIds = new HashSet<>();
        for (DiamondDefinition diamond : diamonds) {
            /** 单位：无。diamond ID 唯一，避免诊断和 remap 歧义。 */
            if (!diamondIds.add(diamond.id())) {
                throw new IllegalArgumentException("duplicate diamond id: " + diamond.id());
            }
            /** 单位：无。两支必须是不同的已定义 chain。 */
            if (!chainIds.contains(diamond.firstChainId()) || !chainIds.contains(diamond.secondChainId())
                    || diamond.firstChainId().equals(diamond.secondChainId())) {
                throw new IllegalArgumentException(
                        "diamond must reference two distinct existing chains: " + diamond.id());
            }
        }
    }
}
