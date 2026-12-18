package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 一条已绑定到具体 Skeleton 的链。只保存不可变身份与顺序视图：原始 {@link ChainDefinition}、
 * 有效 chain ID、root/link/effector 的 Bone 引用，以及可选的 BONE 目标来源 Bone。
 *
 * <p>该类型仅在同一 Skeleton 版本内有效，不缓存姿态或求解 scratch。列表在构造时防御复制，
 * Bone 引用按身份保留；不是求解器状态容器，也不得被用来回写共享定义。</p>
 */
public record BoundIkChain(
        /** 单位：无。不可变原始链定义（role 形式，不含 Bone）。 */
        ChainDefinition definition,
        /** 单位：无。应用 {@link IkBindOptions#chainPrefix()} 后的有效 chain ID。 */
        String id,
        /** 单位：无。链根 Bone；等于有序 links 的首项。 */
        Bone root,
        /** 单位：无。base→tip 顺序的驱动 link Bone；构造时防御复制为不可变列表。 */
        List<Bone> links,
        /** 单位：无。末端测量 Bone；是最后一项 link 的直接子 Bone。 */
        Bone effector,
        /** 单位：无。BONE 目标来源解析后的 Bone；CONSTANT/EXTERNAL 目标为空。 */
        Optional<Bone> targetSource) {

    public BoundIkChain {
        Objects.requireNonNull(definition, "definition");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(effector, "effector");
        links = List.copyOf(Objects.requireNonNull(links, "links"));
        if (links.isEmpty()) {
            throw new IllegalArgumentException("links must not be empty");
        }
        if (links.get(0) != root) {
            throw new IllegalArgumentException("root must be the first link Bone");
        }
        targetSource = targetSource == null ? Optional.empty() : targetSource;
        if (targetSource.isPresent() && targetSource.get() == null) {
            throw new IllegalArgumentException("targetSource must not contain null");
        }
    }

    /** 单位：无。是否存在可解析的 BONE 目标来源。 */
    public boolean hasTargetSource() {
        return targetSource.isPresent();
    }
}
