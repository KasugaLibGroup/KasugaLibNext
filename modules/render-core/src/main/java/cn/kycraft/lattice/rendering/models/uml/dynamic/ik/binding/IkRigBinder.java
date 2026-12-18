package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkCompatibilityProfile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.DlsSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapabilityRequirements;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 把已解码/构造的 {@link IkAssetDefinition} 纯绑定到具体 {@link Skeleton}。
 *
 * <p>本类只读取 Skeleton/Bone：不创建 Bone、不调用 {@code Skeleton.getInverse()}、不改写
 * dynamics、transform、索引或定义。所有依赖具体骨架的错误都以 {@link IkDiagnostic} 返回空 rig，
 * 不抛未分类异常；成功结果按定义顺序保存不可变链。绑定过程无全局缓存，同一不可变定义可分别
 * 绑定到两个独立 Skeleton。</p>
 *
 * <p>能力检查通过 {@link IkSolverRegistry} 注册时快照的 provider 能力完成：只有被某 provider 声明
 * 且覆盖链形态与目标任务的 algorithm/joint/terminal/offset/reference/frame/mask 才接受，否则
 * UNSUPPORTED。registry 重载允许调用方提供自定义 provider；默认 registry 只注册
 * {@code lattice:caliko} 位置后端。</p>
 */
public final class IkRigBinder {

    /** 单位：block^2。bind 空间零段阈值，与既有 Caliko adapter 的 {@code 1e-12} 一致。 */
    static final float ZERO_SEGMENT_DISTANCE_SQUARED = 1.0e-12f;

    private IkRigBinder() {
    }

    /**
     * 使用 {@link IkBindOptions#defaults()} 的便捷重载。
     */
    public static IkBindResult bind(IkAssetDefinition definition, Skeleton skeleton,
            Map<String, Bone> roleBindings) {
        return bind(definition, skeleton, roleBindings, IkBindOptions.defaults());
    }

    /**
     * 使用默认 provider registry（{@link IkSolverRegistry#defaults()}）的便捷重载。
     */
    public static IkBindResult bind(IkAssetDefinition definition, Skeleton skeleton,
            Map<String, Bone> roleBindings, IkBindOptions options) {
        return bind(definition, skeleton, roleBindings, options, IkSolverRegistry.defaults());
    }

    /**
     * 单位：无。纯绑定入口；返回不可变 rig 或分类诊断，不修改任何输入。
     *
     * <p>能力检查使用 registry 注册时快照的 provider 能力集合，而不是再次询问 provider；
     * 因此调用方无法在 bind 之后通过修改 provider.capabilities() 绕过判断。</p>
     *
     * @param definition   已通过构造器自洽校验的不可变定义
     * @param skeleton     本次绑定的具体骨架；只读
     * @param roleBindings role→Bone 映射；key 集合必须与 {@code definition.roles()} 精确相等
     * @param options      chain/group 有效 ID 前缀；null 视作参数错误
     * @param solvers      算法 ID → provider 的不可变 registry；null 视作参数错误
     */
    public static IkBindResult bind(IkAssetDefinition definition, Skeleton skeleton,
            Map<String, Bone> roleBindings, IkBindOptions options, IkSolverRegistry solvers) {
        if (definition == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "definition must not be null");
        }
        if (skeleton == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "skeleton must not be null");
        }
        if (roleBindings == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$.roles", "roleBindings must not be null");
        }
        if (options == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "options must not be null");
        }
        if (solvers == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "solver registry must not be null");
        }

        IkBindResult roleFailure = validateRoleBindings(definition, roleBindings);
        Map<String, Bone> roleMap;
        if (roleFailure != null) {
            return roleFailure;
        }
        roleMap = copyRoleBindings(roleBindings);

        Bone[] bones = skeleton.getBones();
        Bone root = skeleton.getRoot();
        IkDiagnostic hierarchyFailure = validateHierarchy(bones, root);
        if (hierarchyFailure != null) {
            return new IkBindResult(Optional.empty(), List.of(hierarchyFailure));
        }
        for (String role : definition.roles()) {
            if (!containsIdentity(bones, roleMap.get(role))) {
                return failure(IkDiagnostic.Code.FOREIGN_BONE, "$.roles[" + role + "]",
                        "role '" + role + "' maps to a Bone that does not belong to the supplied Skeleton");
            }
        }

        Map<String, TargetDefinition> targets = new LinkedHashMap<>();
        for (TargetDefinition target : definition.targets()) {
            targets.put(target.id(), target);
        }

        String prefix = options.chainPrefix();
        List<ResolvedChain> resolved = new ArrayList<>();
        for (ChainDefinition chain : definition.chains()) {
            ChainResolution resolution = resolveChain(chain, skeleton, roleMap, targets, prefix, solvers);
            if (resolution.error() != null) {
                return new IkBindResult(Optional.empty(), List.of(resolution.error()));
            }
            resolved.add(resolution.chain());
        }

        IkDiagnostic dependencyFailure = validateTargetDependencies(definition, roleMap, resolved);
        if (dependencyFailure != null) {
            return new IkBindResult(Optional.empty(), List.of(dependencyFailure));
        }

        IkDiagnostic diamondFailure = validateDiamonds(definition, resolved, skeleton, prefix);
        if (diamondFailure != null) {
            return new IkBindResult(Optional.empty(), List.of(diamondFailure));
        }

        for (int i = 0; i < resolved.size(); i++) {
            for (int j = i + 1; j < resolved.size(); j++) {
                Bone shared = sharedBone(resolved.get(i).drivers(), resolved.get(j).drivers());
                if (shared != null && !(IkCompatibilityProfile.isLegacy(resolved.get(i).bound().definition())
                        && IkCompatibilityProfile.isLegacy(resolved.get(j).bound().definition()))) {
                    return failure(IkDiagnostic.Code.DRIVER_CONFLICT,
                            "$.chains[" + resolved.get(j).bound().definition().id() + "]",
                            "chains '" + resolved.get(i).bound().definition().id() + "' and '"
                                    + resolved.get(j).bound().definition().id()
                                    + "' both drive Bone '" + shared.getName() + "'");
                }
            }
        }

        List<BoundIkChain> chains = new ArrayList<>(resolved.size());
        for (ResolvedChain chain : resolved) {
            chains.add(chain.bound());
        }
        List<IkDiagnostic> warnings = new ArrayList<>();
        for (ChainDefinition chain : definition.chains()) {
            for (int i = 0; i < chain.links().size(); i++) {
                JointDefinition joint = chain.links().get(i);
                if (!isSpherical(joint)) { continue; }
                boolean singularY = joint.dof() == null;
                if (joint.dof() != null && joint.dof().rotation() != null) {
                    var y = joint.dof().rotation().y();
                    float halfPi = (float) (Math.PI / 2d);
                    singularY = y.state() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState.FREE
                            || (y.state() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState.LIMITED
                            && (y.min() <= -halfPi || y.max() >= halfPi));
                }
                if (singularY) {
                    warnings.add(new IkDiagnostic(IkDiagnostic.Severity.WARNING, IkDiagnostic.Code.GIMBAL_LOCK,
                            "$.chains[" + chain.id() + "].links[" + i + "].dof.rotation.y",
                            "SPHERICAL Y includes +/-90 degrees: Euler Jacobian may lose rank; limits remain unchanged"));
                }
            }
        }
        return new IkBindResult(Optional.of(new BoundIkRig(definition, skeleton, roleMap, chains)), warnings);
    }

    // ------------------------------------------------------------------
    // Role bindings
    // ------------------------------------------------------------------

    /**
     * 返回 null 表示通过；否则返回携带全部已发现分类错误的失败结果。
     */
    private static IkBindResult validateRoleBindings(IkAssetDefinition definition,
            Map<String, Bone> roleBindings) {
        List<IkDiagnostic> errors = new ArrayList<>();
        for (Map.Entry<String, Bone> entry : roleBindings.entrySet()) {
            if (entry.getKey() == null) {
                errors.add(error(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, "$.roles",
                        "roleBindings contains a null role key"));
            } else if (entry.getValue() == null) {
                errors.add(error(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, "$.roles[" + entry.getKey() + "]",
                        "role '" + entry.getKey() + "' maps to a null Bone"));
            }
        }
        if (!errors.isEmpty()) {
            return new IkBindResult(Optional.empty(), errors);
        }

        Set<String> declared = new LinkedHashSet<>(definition.roles());
        Set<String> missing = new LinkedHashSet<>(declared);
        missing.removeAll(roleBindings.keySet());
        Set<String> extra = new LinkedHashSet<>(roleBindings.keySet());
        extra.removeAll(declared);
        for (String role : missing) {
            errors.add(error(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, "$.roles[" + role + "]",
                    "declared role '" + role + "' has no Bone binding"));
        }
        for (String role : extra) {
            errors.add(error(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, "$.roles[" + role + "]",
                    "role binding '" + role + "' is not declared by the asset"));
        }
        if (!errors.isEmpty()) {
            return new IkBindResult(Optional.empty(), errors);
        }

        Map<Bone, String> owners = new IdentityHashMap<>();
        for (String role : definition.roles()) {
            Bone bone = roleBindings.get(role);
            String previous = owners.put(bone, role);
            if (previous != null) {
                errors.add(error(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, "$.roles[" + role + "]",
                        "roles '" + previous + "' and '" + role + "' map to the same Bone"));
            }
        }
        return errors.isEmpty() ? null : new IkBindResult(Optional.empty(), errors);
    }

    private static Map<String, Bone> copyRoleBindings(Map<String, Bone> roleBindings) {
        Map<String, Bone> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Bone> entry : roleBindings.entrySet()) {
            copy.put(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    // ------------------------------------------------------------------
    // Skeleton hierarchy (read-only, identity based)
    // ------------------------------------------------------------------

    /**
     * 单位：无。以身份而不是 name/index 校验骨架层级。遍历前先建身份索引；BFS 遍历 children
     * 检测重复/循环/父子矛盾，再逐 Bone 检查父链可达 root 且无循环。所有循环都有界，损坏的
     * 骨架不会让 binder 挂死。
     */
    private static IkDiagnostic validateHierarchy(Bone[] bones, Bone root) {
        if (bones == null || bones.length == 0) {
            return hierarchyError("skeleton has no bones");
        }
        if (root == null) {
            return hierarchyError("skeleton root is null");
        }
        IdentityHashMap<Bone, Boolean> inArray = new IdentityHashMap<>();
        for (int index = 0; index < bones.length; index++) {
            Bone bone = bones[index];
            if (bone == null) {
                return hierarchyError("skeleton bones contain null at index " + index);
            }
            if (inArray.put(bone, Boolean.TRUE) != null) {
                return hierarchyError("skeleton bones contain duplicate Bone '" + bone.getName() + "'");
            }
        }
        if (!inArray.containsKey(root)) {
            return hierarchyError("skeleton root is not present in skeleton.getBones()");
        }

        IdentityHashMap<Bone, Boolean> reached = new IdentityHashMap<>();
        ArrayDeque<Bone> queue = new ArrayDeque<>();
        reached.put(root, Boolean.TRUE);
        queue.add(root);
        while (!queue.isEmpty()) {
            Bone parent = queue.poll();
            Bone[] children = parent.getChildren();
            if (children == null) {
                continue;
            }
            IdentityHashMap<Bone, Boolean> seenChildren = new IdentityHashMap<>();
            for (Bone child : children) {
                if (child == null) {
                    continue;
                }
                if (seenChildren.put(child, Boolean.TRUE) != null) {
                    return hierarchyError("bone '" + parent.getName() + "' lists child '"
                            + child.getName() + "' more than once");
                }
                if (!inArray.containsKey(child)) {
                    return hierarchyError("child '" + child.getName() + "' of '" + parent.getName()
                            + "' is not present in skeleton.getBones()");
                }
                if (child.getParent() != parent) {
                    return hierarchyError("contradictory parent/child link between '" + parent.getName()
                            + "' and '" + child.getName() + "'");
                }
                if (reached.put(child, Boolean.TRUE) != null) {
                    return hierarchyError("cycle in skeleton child hierarchy at '" + child.getName() + "'");
                }
                queue.add(child);
            }
        }
        if (reached.size() != bones.length) {
            for (Bone bone : bones) {
                if (!reached.containsKey(bone)) {
                    return hierarchyError("bone '" + bone.getName() + "' is disconnected from the root");
                }
            }
        }

        if (root.getParent() != null) {
            return hierarchyError("skeleton root '" + root.getName() + "' has a parent");
        }
        for (Bone bone : bones) {
            Bone parent = bone.getParent();
            if (parent == null) {
                if (bone != root) {
                    return hierarchyError("bone '" + bone.getName() + "' has no parent but is not the root");
                }
                continue;
            }
            if (!containsIdentity(parent.getChildren(), bone)) {
                return hierarchyError("bone '" + bone.getName() + "' is not listed as a child of its parent '"
                        + parent.getName() + "'");
            }
        }

        for (Bone bone : bones) {
            IdentityHashMap<Bone, Boolean> chainSeen = new IdentityHashMap<>();
            Bone current = bone;
            int steps = 0;
            while (current != null && current != root) {
                if (chainSeen.put(current, Boolean.TRUE) != null) {
                    return hierarchyError("cycle in skeleton parent links at '" + current.getName() + "'");
                }
                if (++steps > bones.length) {
                    return hierarchyError("cycle in skeleton parent links at '" + current.getName() + "'");
                }
                Bone parent = current.getParent();
                if (parent == null) {
                    return hierarchyError("bone '" + bone.getName() + "' does not reach the skeleton root");
                }
                current = parent;
            }
        }
        return null;
    }

    private static boolean containsIdentity(Bone[] bones, Bone target) {
        if (bones == null || target == null) {
            return false;
        }
        for (Bone bone : bones) {
            if (bone == target) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Per-chain resolution and staged capability checks
    // ------------------------------------------------------------------

    private record ChainResolution(ResolvedChain chain, IkDiagnostic error) {
        static ChainResolution failure(IkDiagnostic error) {
            return new ChainResolution(null, error);
        }
    }

    private record ResolvedChain(BoundIkChain bound, TargetDefinition target, Set<Bone> drivers) {
    }

    private static ChainResolution resolveChain(ChainDefinition chain,
            Skeleton skeleton, Map<String, Bone> roleMap, Map<String, TargetDefinition> targets, String prefix,
            IkSolverRegistry solvers) {
        String path = "$.chains[" + chain.id() + "]";
        boolean legacy = IkCompatibilityProfile.isLegacy(chain);
        List<Bone> linkBones = new ArrayList<>(chain.links().size());
        for (JointDefinition joint : chain.links()) {
            linkBones.add(roleMap.get(joint.role()));
        }
        Bone chainRoot = roleMap.get(chain.root());
        Bone effector = roleMap.get(chain.effectorRole());

        if (linkBones.get(0) != chainRoot) {
            return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                    "chain root Bone is not the first link Bone"));
        }
        for (int index = 1; index < linkBones.size(); index++) {
            if (legacy ? !isAncestor(linkBones.get(index - 1), linkBones.get(index))
                    : linkBones.get(index).getParent() != linkBones.get(index - 1)) {
                return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                        "link '" + chain.links().get(index).role()
                                + "' is not a direct child of the previous link"));
            }
        }
        for (Bone link : linkBones) {
            if (link == effector) {
                return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                        "effector Bone must not be one of the driven links"));
            }
        }
        if (legacy ? !isAncestor(linkBones.getLast(), effector)
                : effector.getParent() != linkBones.getLast()) {
            return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                    "effector is not a direct child of the last link"));
        }

        if (!legacy) {
            for (int index = 1; index < linkBones.size(); index++) {
                IkDiagnostic segment = checkSegment(skeleton, linkBones.get(index - 1), linkBones.get(index), path);
                if (segment != null) {
                    return ChainResolution.failure(segment);
                }
            }
            IkDiagnostic finalSegment = checkSegment(skeleton, linkBones.get(linkBones.size() - 1), effector, path);
            if (finalSegment != null) {
                return ChainResolution.failure(finalSegment);
            }
            IkDiagnostic hingeGeometry = checkHingeGeometry(skeleton, chain, roleMap, path);
            if (hingeGeometry != null) {
                return ChainResolution.failure(hingeGeometry);
            }
        }
        TargetDefinition target = targets.get(chain.targetId());
        if (target == null) {
            return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_VALUE, path,
                    "chain references an unknown target id: " + chain.targetId()));
        }
        IkDiagnostic capability = checkCapability(chain, target, path, solvers);
        if (capability != null) {
            return ChainResolution.failure(capability);
        }

        Set<Bone> drivers = identitySet();
        for (JointDefinition joint : chain.links()) {
            // FIXED 拥有 0 DOF，不能被当成会旋转的驱动关节（本切片仍因求解器不兑现而拒绝）。
            if (joint.resolveDof().kind() != DofKind.FIXED) {
                drivers.add(roleMap.get(joint.role()));
            }
        }
        if (chain.terminalJoint() != null && chain.terminalJoint().resolveDof().kind() != DofKind.FIXED) {
            drivers.add(roleMap.get(chain.terminalJoint().role()));
        }

        Optional<Bone> targetSource = target.sourceKind() == SourceKind.BONE
                ? Optional.of(roleMap.get(target.sourceRole()))
                : Optional.empty();
        BoundIkChain bound = new BoundIkChain(chain, prefix + chain.id(), chainRoot,
                List.copyOf(linkBones), effector, targetSource);
        return new ChainResolution(new ResolvedChain(bound, target, drivers), null);
    }

    private static boolean isDrivenJoint(JointDefinition joint) {
        return joint.resolveDof().kind() == DofKind.REVOLUTE || isSpherical(joint)
                || joint.resolveDof().translationCount() > 0;
    }

    private static boolean isSpherical(JointDefinition joint) {
        return joint.resolveDof().rotationCount() > 1
                && joint.reference() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference.BIND;
    }

    /**
     * BIND-reference 旋转/平移关节的完整 rig/root/ancestor 帧必须有限、仿射、
     * 正统一 scale 且无 shear/reflection；保留 INPUT free/legacy Caliko 的既有接受范围。
     */
    private static IkDiagnostic checkHingeGeometry(Skeleton skeleton, ChainDefinition chain,
            Map<String, Bone> roleMap, String path) {
        boolean hasHinge = false;
        for (JointDefinition joint : chain.links()) {
            if (isDrivenJoint(joint)) {
                hasHinge = true;
                break;
            }
        }
        if (!hasHinge) {
            return null;
        }
        if (!cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel
                .supportsLocalTransform(skeleton.getTransform())) {
            return unsupported(path, "IK rig Skeleton transform is not finite affine "
                    + "positive-uniform-scale geometry; shear, reflection and non-uniform scale "
                    + "are not supported");
        }
        Set<Bone> checked = identitySet();
        for (JointDefinition joint : chain.links()) {
            if (!isDrivenJoint(joint)) {
                continue;
            }
            Bone bone = roleMap.get(joint.role());
            for (Bone current = bone; current != null; current = current.getParent()) {
                if (!checked.add(current)) {
                    continue;
                }
                if (!cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel
                        .supportsLocalTransform(current.getTransform())) {
                    return unsupported(path, "IK ancestor frame '" + current.getName()
                            + "' for role '" + joint.role() + "' is not finite affine "
                            + "positive-uniform-scale geometry; shear, reflection and non-uniform "
                            + "scale are not supported");
                }
            }
        }
        return null;
    }

    /**
     * 单位：block。用骨架绑定绝对变换副本计算段长；非有限或平方距离小于 {@code 1e-12} 都视为无效。
     */
    private static IkDiagnostic checkSegment(Skeleton skeleton, Bone from, Bone to, String path) {
        Vector3f start;
        Vector3f end;
        try {
            start = bindPosition(skeleton, from);
            end = bindPosition(skeleton, to);
        } catch (IllegalArgumentException exception) {
            return error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                    "missing skeleton binding transform for '" + from.getName() + "' or '"
                            + to.getName() + "'");
        }
        if (!start.isFinite() || !end.isFinite()) {
            return error(IkDiagnostic.Code.ZERO_LENGTH_SEGMENT, path,
                    "non-finite bind-space segment between '" + from.getName() + "' and '"
                            + to.getName() + "'");
        }
        if (start.distanceSquared(end) < ZERO_SEGMENT_DISTANCE_SQUARED) {
            return error(IkDiagnostic.Code.ZERO_LENGTH_SEGMENT, path,
                    "zero-length bind-space segment between '" + from.getName() + "' and '"
                            + to.getName() + "'");
        }
        return null;
    }

    private static Vector3f bindPosition(Skeleton skeleton, Bone bone) {
        Transform absolute = skeleton.getBindingAbsolute(bone).copy();
        return absolute.apply(new Vector3f());
    }

    /**
     * 通过 registry 快照能力判断链/目标是否可支持。未被任何 provider 声明的算法、未声明的
     * joint/terminal/offset/reference/frame/mask 字段以及未实现的失败/姿态策略都显式 UNSUPPORTED，
     * 不静默忽略。自定义 provider 可在绑定阶段通过更完整的能力集合，但 runtime 仍会校验实际写入。
     */
    private static IkDiagnostic checkCapability(ChainDefinition chain, TargetDefinition target, String path,
            IkSolverRegistry solvers) {
        if (chain.failurePolicy() != FailurePolicy.KEEP_LAST_VALID && !IkCompatibilityProfile.isLegacy(chain)) {
            return unsupported(path, "failure policy " + chain.failurePolicy()
                    + " is not implemented; only KEEP_LAST_VALID is accepted");
        }
        if (chain.posePolicy() != PosePolicy.COMPOSE && !(IkCompatibilityProfile.isLegacy(chain)
                && chain.posePolicy() == PosePolicy.LEGACY_REPLACE_LOCAL)) {
            return unsupported(path, "pose policy " + chain.posePolicy()
                    + " is not implemented; only COMPOSE is accepted");
        }
        for (JointDefinition link : chain.links()) {
            if (IkCompatibilityProfile.isLegacy(chain) && link.reference() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference.INPUT
                    && (link.type() == JointType.LEGACY_HINGE || link.type() == JointType.LEGACY_ROTOR)) continue;
            if (link.dof() != null) {
                if (link.resolveDof().translationAxes().stream().anyMatch(axis -> axis.state()
                        == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState.FREE)) {
                    return unsupported(path, "FREE translation is unsupported until finite reachability bounds are defined, role '"
                            + link.role() + "'");
                }
                if (!isDrivenJoint(link)) {
                    return unsupported(path, "joint type " + link.resolveDof().kind() + " on role '" + link.role()
                            + "' is not validated by the core runtime yet");
                }
            }
            if (isDrivenJoint(link)) {
                if (link.reference() != cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference.BIND) {
                    return unsupported(path, "HINGE joint on role '" + link.role()
                            + "' requires BIND reference; INPUT is not supported");
                }
                continue;
            }
            if (link.type() != JointType.FREE_ROTATION && link.type() != JointType.LEGACY_EULER) {
                return unsupported(path, "joint type " + link.type() + " on role '" + link.role()
                        + "' is not validated by the core runtime yet; only FREE_ROTATION, "
                        + "LEGACY_EULER and BIND-reference HINGE links are accepted");
            }
        }
        if (chain.terminalJoint() != null && chain.terminalJoint().dof() != null) {
            return unsupported(path, "explicit terminal DOF is not supported");
        }
        if (chain.terminalJoint() != null && chain.terminalJoint().type() != JointType.FREE_ROTATION) {
            return unsupported(path, "terminal joint type " + chain.terminalJoint().type()
                    + " is not validated by the core runtime yet; only a FREE_ROTATION terminal "
                    + "is accepted until the P3 joint model exists");
        }
        if (target.mode() == TargetMode.LEGACY_DIRECTION && !IkCompatibilityProfile.isLegacy(chain))
            return unsupported(path, "LEGACY_DIRECTION requires a legacy compatibility profile");
        String algorithm = chain.solver().algorithm();
        var capabilities = solvers.capabilitiesOf(algorithm);
        if (capabilities.isEmpty()) {
            return unsupported(path, "solver algorithm '" + algorithm
                    + "' has no registered provider; register a provider with a matching id");
        }
        if (chain.links().stream().anyMatch(link -> link.dof() != null)
                && !capabilities.get().contains(IkCapability.PER_AXIS_DOF)) {
            return unsupported(path, "solver algorithm '" + algorithm
                    + "' does not declare required capability PER_AXIS_DOF");
        }
        for (IkCapability required : IkCapabilityRequirements.forChainTarget(chain, target)) {
            if (!capabilities.get().contains(required)) {
                return unsupported(path, "solver algorithm '" + algorithm
                        + "' does not declare required capability " + required);
            }
        }
        if (DlsSolverProvider.ID.equals(algorithm)) {
            String violation = DlsSolverProvider.validate(chain);
            if (violation != null) {
                return unsupported(path, violation);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Target dependency / driver ownership / diamonds
    // ------------------------------------------------------------------

    private static boolean isAncestor(Bone ancestor, Bone child) {
        for (Bone current = child.getParent(); current != null; current = current.getParent())
            if (current == ancestor) return true;
        return false;
    }

    /**
     * 按链间依赖图校验 BONE 目标：仅当链 X 实际引用的 BONE 目标来源骨落在链 Y 的驱动骨或其子树内时
     * 才画有向边 X -> Y。拒绝任意长度的环（含自环），并要求链声明顺序是拓扑序（Y 必须排在 X 前）。
     * 未被任何链引用的目标不产生依赖边。legacy profile 的既有豁免（目标仅被 legacy 链引用）保持不变。
     */
    private static IkDiagnostic validateTargetDependencies(IkAssetDefinition definition,
            Map<String, Bone> roleMap, List<ResolvedChain> resolved) {
        int count = resolved.size();
        Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        Map<String, Integer> order = new LinkedHashMap<>();
        Set<String> legacyTargets = new HashSet<>();
        for (TargetDefinition target : definition.targets()) {
            boolean referenced = false;
            boolean allLegacy = true;
            for (ChainDefinition chain : definition.chains()) {
                if (!chain.targetId().equals(target.id())) {
                    continue;
                }
                referenced = true;
                allLegacy &= IkCompatibilityProfile.isLegacy(chain);
            }
            if (referenced && allLegacy) {
                legacyTargets.add(target.id());
            }
        }
        for (int xIndex = 0; xIndex < count; xIndex++) {
            ResolvedChain x = resolved.get(xIndex);
            String xId = x.bound().definition().id();
            order.put(xId, xIndex);
            Set<String> edges = new LinkedHashSet<>();
            dependencies.put(xId, edges);
            TargetDefinition target = x.target();
            if (target.sourceKind() != SourceKind.BONE || legacyTargets.contains(target.id())) {
                continue;
            }
            Bone source = roleMap.get(target.sourceRole());
            if (source == null) {
                continue;
            }
            for (ResolvedChain y : resolved) {
                if (isDriverOrDescendant(source, y.drivers())) {
                    edges.add(y.bound().definition().id());
                }
            }
        }

        Map<String, Integer> visitState = new LinkedHashMap<>();
        List<String> stack = new ArrayList<>();
        for (ResolvedChain resolvedChain : resolved) {
            String chainId = resolvedChain.bound().definition().id();
            if (visitState.getOrDefault(chainId, 0) != 0) {
                continue;
            }
            List<String> cycle = findDependencyCycle(chainId, dependencies, visitState, stack);
            if (cycle != null) {
                return error(IkDiagnostic.Code.TARGET_DEPENDENCY, "$.chains[" + cycle.get(0) + "]",
                        "chain dependency cycle: " + String.join(" -> ", cycle));
            }
        }

        for (int xIndex = 0; xIndex < count; xIndex++) {
            ResolvedChain x = resolved.get(xIndex);
            String xId = x.bound().definition().id();
            for (String yId : dependencies.get(xId)) {
                int yIndex = order.get(yId);
                if (yIndex > xIndex) {
                    return error(IkDiagnostic.Code.TARGET_DEPENDENCY, "$.chains[" + xId + "]",
                            "chain '" + xId + "' depends on chain '" + yId
                                    + "' through BONE target '" + x.target().id() + "'; chain '"
                                    + yId + "' must be declared before chain '" + xId + "'");
                }
            }
        }
        return null;
    }

    private static List<String> findDependencyCycle(String chainId, Map<String, Set<String>> dependencies,
            Map<String, Integer> visitState, List<String> stack) {
        visitState.put(chainId, 1);
        stack.add(chainId);
        for (String dependency : dependencies.get(chainId)) {
            int state = visitState.getOrDefault(dependency, 0);
            if (state == 1) {
                int start = stack.indexOf(dependency);
                List<String> cycle = new ArrayList<>(stack.subList(start, stack.size()));
                cycle.add(dependency);
                return cycle;
            }
            if (state == 0) {
                List<String> found = findDependencyCycle(dependency, dependencies, visitState, stack);
                if (found != null) {
                    return found;
                }
            }
        }
        stack.remove(stack.size() - 1);
        visitState.put(chainId, 2);
        return null;
    }

    private static boolean isDriverOrDescendant(Bone source, Set<Bone> drivers) {
        if (drivers.contains(source)) {
            return true;
        }
        IdentityHashMap<Bone, Boolean> seen = new IdentityHashMap<>();
        Bone current = source.getParent();
        int steps = 0;
        while (current != null) {
            if (drivers.contains(current)) {
                return true;
            }
            if (seen.put(current, Boolean.TRUE) != null || ++steps > 1_000_000) {
                // 已校验的层级不会走到这里；损坏骨架保守按依赖处理，避免挂死。
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    private static IkDiagnostic validateDiamonds(IkAssetDefinition definition, List<ResolvedChain> resolved,
            Skeleton skeleton, String prefix) {
        if (definition.diamonds().isEmpty()) {
            return null;
        }
        Map<String, ResolvedChain> byDefinitionId = new LinkedHashMap<>();
        Set<String> effectiveChainIds = new HashSet<>();
        for (ResolvedChain chain : resolved) {
            byDefinitionId.put(chain.bound().definition().id(), chain);
            effectiveChainIds.add(chain.bound().id());
        }

        Set<String> groupedChains = new HashSet<>();
        Set<String> effectiveGroupIds = new HashSet<>();
        for (DiamondDefinition diamond : definition.diamonds()) {
            String path = "$.diamonds[" + diamond.id() + "]";
            String effectiveGroupId = prefix + diamond.id();
            if (!effectiveGroupIds.add(effectiveGroupId) || effectiveChainIds.contains(effectiveGroupId)) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "effective diamond id '" + effectiveGroupId + "' collides with another group or chain id");
            }
            if (!groupedChains.add(diamond.firstChainId()) || !groupedChains.add(diamond.secondChainId())) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "a chain belongs to more than one diamond group");
            }

            ResolvedChain first = byDefinitionId.get(diamond.firstChainId());
            ResolvedChain second = byDefinitionId.get(diamond.secondChainId());
            if (first == null || second == null) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond references a chain that is not bound");
            }
            if (!first.bound().definition().solver().algorithm()
                    .equals(second.bound().definition().solver().algorithm())) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must use the same compatible provider");
            }
            if (DlsSolverProvider.ID.equals(first.bound().definition().solver().algorithm())) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "lattice:dls is a single-chain solver and cannot join a diamond group");
            }
            if (first.target().mode() != TargetMode.POSITION
                    || second.target().mode() != TargetMode.POSITION) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must be position tasks without a pose task");
            }
            if (first.bound().definition().posePolicy() != second.bound().definition().posePolicy()
                    || first.bound().definition().failurePolicy() != second.bound().definition().failurePolicy())
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path, "diamond branches must use the same pose and failure policy");
            if (first.bound().definition().terminalJoint() != null
                    || second.bound().definition().terminalJoint() != null) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must not carry a terminal joint");
            }
            if (first.bound().root() == second.bound().root()) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must have distinct root Bones");
            }
            Bone shared = sharedBone(first.drivers(), second.drivers());
            if (shared != null) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must have disjoint driven Bones, but share '"
                                + shared.getName() + "'");
            }
            if (!pivotsCoincident(skeleton, first.bound().root(), second.bound().root(), diamond.tolerance())) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond root bind pivots are not coincident within tolerance "
                                + diamond.tolerance());
            }
        }
        return null;
    }

    private static boolean pivotsCoincident(Skeleton skeleton, Bone first, Bone second, float tolerance) {
        Vector3f firstPivot;
        Vector3f secondPivot;
        try {
            firstPivot = bindPosition(skeleton, first);
            secondPivot = bindPosition(skeleton, second);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        if (!firstPivot.isFinite() || !secondPivot.isFinite()) {
            return false;
        }
        double distanceSquared = firstPivot.distanceSquared(secondPivot);
        return distanceSquared <= (double) tolerance * tolerance;
    }

    private static Bone sharedBone(Set<Bone> first, Set<Bone> second) {
        Set<Bone> smaller = first.size() <= second.size() ? first : second;
        Set<Bone> larger = smaller == first ? second : first;
        for (Bone bone : smaller) {
            if (larger.contains(bone)) {
                return bone;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Diagnostics helpers
    // ------------------------------------------------------------------

    private static Set<Bone> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static IkBindResult failure(IkDiagnostic.Code code, String path, String message) {
        return new IkBindResult(Optional.empty(), List.of(error(code, path, message)));
    }

    private static IkDiagnostic error(IkDiagnostic.Code code, String path, String message) {
        return new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, path, message);
    }

    private static IkDiagnostic hierarchyError(String message) {
        return error(IkDiagnostic.Code.INVALID_HIERARCHY, "$.skeleton", message);
    }

    private static IkDiagnostic unsupported(String path, String message) {
        return error(IkDiagnostic.Code.UNSUPPORTED, path, message);
    }
}
