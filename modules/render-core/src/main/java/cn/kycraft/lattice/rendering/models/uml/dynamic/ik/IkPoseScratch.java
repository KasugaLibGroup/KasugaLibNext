package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkLegacyPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.*;
import org.joml.*;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 单次 evaluate 的候选姿态 scratch。复制本步 baseLocal/bindLocal/correction，维护一份独立的
 * FK absolute 缓存；求解器只读这里的候选绝对姿态，写 correction 也只落到这份 scratch。
 * 不触碰 Bone.transform、共享 Skeleton、dynamics 或宿主 pose。
 */
final class IkPoseScratch implements IkPoseAccess, IkPoseWriter {

    private final Bone root;
    private final Skeleton skeleton;
    private final Map<Bone,Transform> legacyBindMorph = new IdentityHashMap<>();
    private final Map<Bone,Transform> legacyAuthored = new IdentityHashMap<>();
    private final Map<Bone,Transform> legacyLocals = new IdentityHashMap<>();
    private final Set<Bone> evaluating = Collections.newSetFromMap(new IdentityHashMap<>());
    private final boolean legacyLayout;
    private final Map<Bone, Transform> baseLocal = new IdentityHashMap<>();
    private final Map<Bone, Transform> bindLocal = new IdentityHashMap<>();
    private final Map<Bone, Transform> corrections = new IdentityHashMap<>();
    private final Map<Bone, Transform> absolutes = new IdentityHashMap<>();
    private final Set<Bone> written = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Bone> foreignWrites = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Transform rootParent;
    private final Transform legacyRootFrame;

    IkPoseScratch(Skeleton skeleton, IkPoseAccess source) {
        this.root = skeleton.getRoot();
        this.skeleton = skeleton;
        IkPoseScratch prior = source instanceof IkPoseScratch scratch ? scratch : null;
        legacyLayout = prior != null ? prior.legacyLayout : source instanceof IkLegacyPoseAccess;
        for (Bone bone : skeleton.getBones()) {
            baseLocal.put(bone, source.readBaseLocal(bone, new Transform()));
            bindLocal.put(bone, source.readBindLocal(bone, new Transform()));
            corrections.put(bone, source.readCorrection(bone, new Transform()));
            if (legacyLayout) {
                legacyBindMorph.put(bone, prior != null ? prior.legacyBindMorph.get(bone).copy()
                        : ((IkLegacyPoseAccess) source).readLegacyBindMorph(bone,new Transform()));
                legacyAuthored.put(bone, prior != null ? prior.legacyAuthored.get(bone).copy()
                        : ((IkLegacyPoseAccess) source).readLegacyAuthored(bone,new Transform()));
                absolutes.put(bone,source.readAbsolute(bone,new Transform()));
            }
        }
        Transform preRootAbsolute = source.readAbsolute(root, new Transform());
        Transform localRoot = baseLocal.get(root).copy().mul(corrections.get(root));
        this.rootParent = legacyLayout ? new Transform() : preRootAbsolute.mul(localRoot.invert());
        this.legacyRootFrame = legacyLayout ? (prior != null ? prior.legacyRootFrame.copy()
                : ((IkLegacyPoseAccess) source).readLegacyRootFrame(new Transform())) : null;
        if (!legacyLayout) recomputeAll();
    }

    void recomputeAll() {
        if (legacyLayout) { recomputeLegacy(root); return; }
        absolutes.put(root, rootParent.copy().mul(local(root)));
        recomputeChildren(root);
    }

    @Override
    public Transform readAbsolute(Bone bone, Transform destination) {
        return destination.set(absolute(bone));
    }

    @Override
    public Transform readBaseLocal(Bone bone, Transform destination) {
        return destination.set(require(baseLocal, bone, "baseLocal"));
    }

    @Override
    public Transform readBindLocal(Bone bone, Transform destination) {
        return destination.set(require(bindLocal, bone, "bindLocal"));
    }

    @Override
    public Transform readCorrection(Bone bone, Transform destination) {
        return destination.set(require(corrections, bone, "correction"));
    }

    /**
     * 当前已提交工作姿态下骨架根的父级帧。普通布局中根父级帧在批次内保持不变；legacy 布局与旧
     * 契约一致，由当前根绝对帧与根局部姿态还原。
     */
    Transform readRootParentFrame(Transform destination) {
        if (!legacyLayout) {
            return destination.set(rootParent);
        }
        Transform localRoot = require(baseLocal, root, "baseLocal").copy()
                .mul(require(corrections, root, "correction"));
        return destination.set(absolute(root)).mul(localRoot.invert());
    }

    @Override
    public void setCorrection(Bone bone, Transform correction) {
        if (!corrections.containsKey(bone)) {
            foreignWrites.add(bone);
            return;
        }
        if (correction == null) {
            throw new IllegalArgumentException("correction must not be null");
        }
        corrections.put(bone, correction.copy());
        written.add(bone);
        if (!legacyLayout) recomputeSubtree(bone);
    }

    @Override
    public void refreshFrom(Bone driver) {
        if (corrections.containsKey(driver)) {
            if (legacyLayout) recomputeLegacy(skeleton.getDynamics().poseConstraints().isEmpty() ? driver : root);
            else recomputeSubtree(driver);
        }
    }

    /** 单位：无。开始一次链尝试前清空写入跟踪，避免上一条链的写入污染校验。 */
    void beginAttempt() {
        written.clear();
        foreignWrites.clear();
    }

    Transform correctionCopy(Bone bone) {
        return require(corrections, bone, "correction").copy();
    }

    /** 单位：无。所有缓存矩阵/normal 有限，用于在库调用前拒绝坏死输入。 */
    boolean isFinite() {
        if (!IkCorrectionValidation.isFinite(rootParent)
                || legacyLayout && !IkCorrectionValidation.isFinite(legacyRootFrame)) {
            return false;
        }
        for (Map<Bone, Transform> values : java.util.List.of(baseLocal, bindLocal, corrections, absolutes)) {
            for (Transform value : values.values()) {
                if (!IkCorrectionValidation.isFinite(value)
                        || !value.invertTransform().isFinite()) {
                    return false;
                }
            }
        }
        return true;
    }

    Set<Bone> writtenBones() {
        return Collections.unmodifiableSet(written);
    }

    Set<Bone> foreignWrites() {
        return Collections.unmodifiableSet(foreignWrites);
    }

    private void recomputeLegacy(Bone driver) {
        legacyLocals.clear(); evaluating.clear();
        java.util.ArrayDeque<Bone> queue = new java.util.ArrayDeque<>();
        queue.add(driver);
        while (!queue.isEmpty()) {
            Bone bone = queue.remove();
            Transform prefix = bone == root ? legacyRootFrame.copy()
                    : absolute(bone.getParent()).copy().mul(legacyBindMorph.get(bone));
            absolutes.put(bone,prefix.mul(legacyLocal(bone)));
            if (bone.getChildren() != null) for (Bone child : bone.getChildren())
                if (child != null) queue.add(child);
        }
    }

    private Transform legacyLocal(Bone bone) {
        Transform cached = legacyLocals.get(bone);
        if (cached != null) return cached;
        if (!evaluating.add(bone)) throw new IllegalArgumentException("cyclic transform inheritance");
        Transform local = legacyAuthored.get(bone).copy();
        BonePoseConstraint constraint = skeleton.getDynamics().poseConstraints().get(bone);
        if (constraint != null) {
            TransformInheritance inherit = constraint.inheritance();
            if (inherit != null) {
                Transform source = legacyLocal(inherit.source());
                if (inherit.translation()) {
                    Vector3f position = new Vector3f(source.transform().m30(),source.transform().m31(),source.transform().m32());
                    local.translateWorld(position.mul(inherit.weight()));
                }
                if (inherit.rotation()) local.mul(new Quaternionf().slerp(source.getRotation(),inherit.weight()));
            }
            if (constraint.hasFixedAxis()) {
                Vector3f axis = constraint.fixedAxis();
                Quaternionf rotation = new Quaternionf().setFromUnnormalized(local.transform()).normalize();
                float projection = new Vector3f(rotation.x,rotation.y,rotation.z).dot(axis);
                Quaternionf twist = new Quaternionf(axis.x * projection,axis.y * projection,axis.z * projection,rotation.w);
                if (twist.lengthSquared() < 1e-12f) twist.identity(); else twist.normalize();
                local.set(new Matrix4f().translationRotateScale(local.transform().getTranslation(new Vector3f()),
                        twist,local.transform().getScale(new Vector3f())));
            }
        }
        local.mul(corrections.get(bone));
        evaluating.remove(bone); legacyLocals.put(bone,local);
        return local;
    }

    private Transform absolute(Bone bone) {
        Transform absolute = absolutes.get(bone);
        if (absolute == null) {
            throw new IllegalArgumentException("bone is not part of the candidate skeleton: " + bone.getName());
        }
        return absolute;
    }

    private Transform local(Bone bone) {
        return require(baseLocal, bone, "baseLocal").copy()
                .mul(require(corrections, bone, "correction"));
    }

    private void recomputeSubtree(Bone bone) {
        if (!corrections.containsKey(bone)) {
            return;
        }
        Transform parentAbsolute = bone == root ? rootParent : absolute(bone.getParent());
        absolutes.put(bone, parentAbsolute.copy().mul(local(bone)));
        recomputeChildren(bone);
    }

    private void recomputeChildren(Bone bone) {
        Bone[] children = bone.getChildren();
        if (children == null) {
            return;
        }
        for (Bone child : children) {
            if (child == null || !corrections.containsKey(child)) {
                continue;
            }
            absolutes.put(child, absolute(bone).copy().mul(local(child)));
            recomputeChildren(child);
        }
    }

    private static Transform require(Map<Bone, Transform> values, Bone bone, String name) {
        Transform value = values.get(bone);
        if (value == null) {
            throw new IllegalArgumentException(name + " has no entry for bone: " + bone.getName());
        }
        return value;
    }
}
