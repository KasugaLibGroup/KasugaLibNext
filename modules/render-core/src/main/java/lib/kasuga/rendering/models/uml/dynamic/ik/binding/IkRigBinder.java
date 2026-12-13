package lib.kasuga.rendering.models.uml.dynamic.ik.binding;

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

import org.joml.Quaternionf;
import org.joml.Vector3f;

import lib.kasuga.rendering.models.uml.dynamic.ik.ChainDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.DiamondDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.IkPose;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointReference;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointType;
import lib.kasuga.rendering.models.uml.dynamic.ik.SourceKind;
import lib.kasuga.rendering.models.uml.dynamic.ik.TargetDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.TargetMode;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;
import lib.kasuga.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 把已解码/构造的 {@link IkAssetDefinition} 纯绑定到具体 {@link Skeleton}。
 *
 * <p>本类只读取 Skeleton/Bone：不创建 Bone、不调用 {@code Skeleton.getInverse()}、不改写
 * dynamics、transform、索引或定义。所有依赖具体骨架的错误都以 {@link IkDiagnostic} 返回空 rig，
 * 不抛未分类异常；成功结果按定义顺序保存不可变链。绑定过程无全局缓存，同一不可变定义可分别
 * 绑定到两个独立 Skeleton。</p>
 *
 * <p>本切片刻意只做能力<b>暂存</b>：静态接受 {@code kasuga:caliko} 的位置任务，识别但拒绝
 * 尚未实现的机械 joint、terminal、非 identity offset/frame 与 LEGACY_DIRECTION 目标。
 * batch 2 的 provider registry 重载会替换这里的静态能力判断，本切片不放置 registry 或 solver 占位类。</p>
 */
public final class IkRigBinder {

    /** 单位：block^2。bind 空间零段阈值，与既有 Caliko adapter 的 {@code 1e-12} 一致。 */
    static final float ZERO_SEGMENT_DISTANCE_SQUARED = 1.0e-12f;

    /** 单位：无。本切片唯一接受且已实现默认后端的算法 ID。 */
    static final String CALIKO_ALGORITHM = "kasuga:caliko";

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
     * 单位：无。纯绑定入口；返回不可变 rig 或分类诊断，不修改任何输入。
     *
     * @param definition   已通过构造器自洽校验的不可变定义
     * @param skeleton     本次绑定的具体骨架；只读
     * @param roleBindings role→Bone 映射；key 集合必须与 {@code definition.roles()} 精确相等
     * @param options      chain/group 有效 ID 前缀；null 视作参数错误
     */
    public static IkBindResult bind(IkAssetDefinition definition, Skeleton skeleton,
            Map<String, Bone> roleBindings, IkBindOptions options) {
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
            ChainResolution resolution = resolveChain(chain, skeleton, roleMap, targets, prefix);
            if (resolution.error() != null) {
                return new IkBindResult(Optional.empty(), List.of(resolution.error()));
            }
            resolved.add(resolution.chain());
        }

        Set<Bone> allDrivers = identitySet();
        for (ResolvedChain chain : resolved) {
            allDrivers.addAll(chain.drivers());
        }
        for (TargetDefinition target : definition.targets()) {
            if (target.sourceKind() != SourceKind.BONE) {
                continue;
            }
            Bone source = roleMap.get(target.sourceRole());
            if (isDriverOrDescendant(source, allDrivers)) {
                return failure(IkDiagnostic.Code.TARGET_DEPENDENCY,
                        "$.targets[" + target.id() + "]",
                        "BONE target source role '" + target.sourceRole()
                                + "' resolves to a driven Bone or a descendant of one");
            }
        }

        IkDiagnostic diamondFailure = validateDiamonds(definition, resolved, skeleton, prefix);
        if (diamondFailure != null) {
            return new IkBindResult(Optional.empty(), List.of(diamondFailure));
        }

        for (int i = 0; i < resolved.size(); i++) {
            for (int j = i + 1; j < resolved.size(); j++) {
                Bone shared = sharedBone(resolved.get(i).drivers(), resolved.get(j).drivers());
                if (shared != null) {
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
        return IkBindResult.success(new BoundIkRig(definition, skeleton, roleMap, chains));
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
            Skeleton skeleton, Map<String, Bone> roleMap, Map<String, TargetDefinition> targets, String prefix) {
        String path = "$.chains[" + chain.id() + "]";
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
            if (linkBones.get(index).getParent() != linkBones.get(index - 1)) {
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
        if (effector.getParent() != linkBones.get(linkBones.size() - 1)) {
            return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_HIERARCHY, path,
                    "effector is not a direct child of the last link"));
        }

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

        TargetDefinition target = targets.get(chain.targetId());
        if (target == null) {
            return ChainResolution.failure(error(IkDiagnostic.Code.INVALID_VALUE, path,
                    "chain references an unknown target id: " + chain.targetId()));
        }
        IkDiagnostic capability = checkCapability(chain, target, path);
        if (capability != null) {
            return ChainResolution.failure(capability);
        }

        Set<Bone> drivers = identitySet();
        for (JointDefinition joint : chain.links()) {
            // FIXED 拥有 0 DOF，不能被当成会旋转的驱动关节（本切片仍因求解器不兑现而拒绝）。
            if (joint.type() != JointType.FIXED) {
                drivers.add(roleMap.get(joint.role()));
            }
        }
        if (chain.terminalJoint() != null && chain.terminalJoint().type() != JointType.FIXED) {
            drivers.add(roleMap.get(chain.terminalJoint().role()));
        }

        Optional<Bone> targetSource = target.sourceKind() == SourceKind.BONE
                ? Optional.of(roleMap.get(target.sourceRole()))
                : Optional.empty();
        BoundIkChain bound = new BoundIkChain(chain, prefix + chain.id(), chainRoot,
                List.copyOf(linkBones), effector, targetSource);
        return new ChainResolution(new ResolvedChain(bound, target, drivers), null);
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
     * 当前暂存能力：只接受 {@code kasuga:caliko} 的完整 xyz 位置任务、identity effectorOffset、
     * 无 terminal，以及 INPUT 参考 + identity frame 的 FREE_ROTATION / LEGACY_EULER link。
     * 尚未实现的行为一律 UNSUPPORTED，不静默忽略字段。
     */
    private static IkDiagnostic checkCapability(ChainDefinition chain, TargetDefinition target, String path) {
        if (!CALIKO_ALGORITHM.equals(chain.solver().algorithm())) {
            return unsupported(path, "solver algorithm '" + chain.solver().algorithm()
                    + "' is not supported by the staged binder; only " + CALIKO_ALGORITHM + " is accepted");
        }
        if (target.mode() == TargetMode.LEGACY_DIRECTION) {
            return unsupported(path, "LEGACY_DIRECTION targets need the compatibility projection "
                    + "that is not implemented in this slice");
        }
        if (isOrientationActive(target)) {
            return unsupported(path, "kasuga:caliko cannot solve an active orientation task");
        }
        if (!target.mask().px() || !target.mask().py() || !target.mask().pz()) {
            return unsupported(path, "kasuga:caliko requires the full xyz position mask; "
                    + "partial position masks are not supported");
        }
        if (target.weights().position() <= 0f) {
            return unsupported(path, "kasuga:caliko requires a positive position task weight");
        }
        if (!isIdentityPose(chain.effectorOffset())) {
            return unsupported(path, "kasuga:caliko requires an identity effectorOffset");
        }
        if (chain.terminalJoint() != null) {
            return unsupported(path, "terminal joints are not supported by the staged caliko binding");
        }
        for (JointDefinition joint : chain.links()) {
            if (joint.type() != JointType.FREE_ROTATION && joint.type() != JointType.LEGACY_EULER) {
                return unsupported(path, "joint type " + joint.type() + " on role '" + joint.role()
                        + "' is not supported by the staged binding; only FREE_ROTATION and LEGACY_EULER "
                        + "are accepted");
            }
            if (joint.reference() != JointReference.INPUT) {
                return unsupported(path, "joint role '" + joint.role()
                        + "' uses " + joint.reference() + " reference; only INPUT is supported");
            }
            if (!isIdentityQuaternion(joint.frameOrientation())) {
                return unsupported(path, "joint role '" + joint.role()
                        + "' uses a non-identity frameOrientation");
            }
        }
        return null;
    }

    private static boolean isOrientationActive(TargetDefinition target) {
        return target.weights().orientation() > 0f
                && (target.mask().rx() || target.mask().ry() || target.mask().rz());
    }

    private static boolean isIdentityPose(IkPose pose) {
        Vector3f position = pose.position();
        return position.x == 0f && position.y == 0f && position.z == 0f
                && isIdentityQuaternion(pose.orientation());
    }

    private static boolean isIdentityQuaternion(Quaternionf quaternion) {
        return quaternion.x == 0f && quaternion.y == 0f && quaternion.z == 0f
                && Math.abs(quaternion.w) == 1f;
    }

    // ------------------------------------------------------------------
    // Target dependency / driver ownership / diamonds
    // ------------------------------------------------------------------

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
            if (first.target().mode() != TargetMode.POSITION
                    || second.target().mode() != TargetMode.POSITION) {
                return error(IkDiagnostic.Code.INVALID_DIAMOND, path,
                        "diamond branches must be position tasks without a pose task");
            }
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
