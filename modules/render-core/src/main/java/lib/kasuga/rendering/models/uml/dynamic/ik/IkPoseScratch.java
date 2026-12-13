package lib.kasuga.rendering.models.uml.dynamic.ik;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;
import lib.kasuga.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 单次 evaluate 的候选姿态 scratch。复制本步 baseLocal/bindLocal/correction，维护一份独立的
 * FK absolute 缓存；求解器只读这里的候选绝对姿态，写 correction 也只落到这份 scratch。
 * 不触碰 Bone.transform、共享 Skeleton、dynamics 或宿主 pose。
 */
final class IkPoseScratch implements IkPoseAccess, IkPoseWriter {

    private final Bone root;
    private final Map<Bone, Transform> baseLocal = new IdentityHashMap<>();
    private final Map<Bone, Transform> bindLocal = new IdentityHashMap<>();
    private final Map<Bone, Transform> corrections = new IdentityHashMap<>();
    private final Map<Bone, Transform> absolutes = new IdentityHashMap<>();
    private final Set<Bone> written = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Bone> foreignWrites = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Transform rootParent;

    IkPoseScratch(Skeleton skeleton, IkPoseAccess source) {
        this.root = skeleton.getRoot();
        for (Bone bone : skeleton.getBones()) {
            baseLocal.put(bone, source.readBaseLocal(bone, new Transform()));
            bindLocal.put(bone, source.readBindLocal(bone, new Transform()));
            corrections.put(bone, source.readCorrection(bone, new Transform()));
        }
        Transform preRootAbsolute = source.readAbsolute(root, new Transform());
        Transform localRoot = baseLocal.get(root).copy().mul(corrections.get(root));
        this.rootParent = preRootAbsolute.mul(localRoot.invert());
        recomputeAll();
    }

    void recomputeAll() {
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
        recomputeSubtree(bone);
    }

    @Override
    public void refreshFrom(Bone driver) {
        if (corrections.containsKey(driver)) {
            recomputeSubtree(driver);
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
        if (!IkCorrectionValidation.isFinite(rootParent)) {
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
