package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 单链 REVOLUTE/SPHERICAL/PRISMATIC/MIXED DOF 的 FK/Jacobian 数学边界。
 *
 * <pre>
 * L_i(q_i) = baseLocal_i * correction(q_i) = T(baseOrigin_i + R_bind_i R_frame_i q_translation_i) * S_base_i * R_desired_i(q_i)
 * A_i     = A_parent * L_i
 * axis_i  = Rot(A_i) * (R_frame_i * axis_i)
 * pivot_i = position(A_i)
 * E       = A_last * inverse(A_last_0) * A_effector_0 * offset
 * </pre>
 *
 * <p>关节角按弧度、位置按 block。捕获时冻结父帧、authored base、绑定模型、effector 相对帧与
 * 链 effector offset；之后只依赖 {@code q} 求值。不读取或修改 Bone/Skeleton，不保存跨调用状态。</p>
 */
public final class DlsChainKinematics {

    private final int dofCount;
    private final int[] jointOffsets;
    private final int[] dofJoints;
    private final JointDofModel[] models;
    private final Transform[] baseLocals;
    private final Bone[] linkBones;
    private final Transform rootParent;
    private final Transform effectorRelative;
    private final Transform effectorOffset;

    private DlsChainKinematics(int dofCount, int[] jointOffsets, int[] dofJoints,
            JointDofModel[] models, Transform[] baseLocals,
            Bone[] linkBones, Transform rootParent, Transform effectorRelative, Transform effectorOffset) {
        this.dofCount = dofCount;
        this.jointOffsets = jointOffsets;
        this.dofJoints = dofJoints;
        this.models = models;
        this.baseLocals = baseLocals;
        this.linkBones = linkBones;
        this.rootParent = rootParent;
        this.effectorRelative = effectorRelative;
        this.effectorOffset = effectorOffset;
    }

    /**
     * 单位：无。从候选姿态冻结本步几何。全部 link 都是 BIND 参考的旋转/平移关节；
     * 不满足时抛出 {@link IllegalArgumentException}，由 runtime/provider 归类为无效输入。
     */
    public static DlsChainKinematics capture(BoundIkChain chain, IkPoseAccess pose) {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(pose, "pose");
        int count = chain.links().size();
        if (count == 0) {
            throw new IllegalArgumentException("chain has no links");
        }
        JointDofModel[] models = new JointDofModel[count];
        int[] offsets = new int[count + 1];
        Transform[] baseLocals = new Transform[count];
        Bone[] linkBones = new Bone[count];
        for (int index = 0; index < count; index++) {
            Bone bone = chain.links().get(index);
            JointDefinition joint = chain.definition().links().get(index);
            models[index] = new JointDofModel(pose.readBindLocal(bone, new Transform()), joint);
            offsets[index + 1] = offsets[index] + joint.resolveDof().activeCount();
            baseLocals[index] = pose.readBaseLocal(bone, new Transform());
            linkBones[index] = bone;
            if (!HingeJointModel.supportsLocalTransform(baseLocals[index])) {
                throw new IllegalArgumentException("base local for '" + bone.getName()
                        + "' is not finite affine positive-uniform-scale geometry");
            }
        }
        Bone root = chain.links().get(0);
        Transform rootAbsolute = pose.readAbsolute(root, new Transform());
        Transform rootLocal = baseLocals[0].copy().mul(pose.readCorrection(root, new Transform()));
        if (!HingeJointModel.supportsLocalTransform(rootLocal)) {
            throw new IllegalArgumentException("root local transform is not supported hinge geometry");
        }
        Transform rootParent = rootAbsolute.copy().mul(rootLocal.invert());
        Bone last = chain.links().get(count - 1);
        Transform lastAbsolute = pose.readAbsolute(last, new Transform());
        Transform effectorAbsolute = pose.readAbsolute(chain.effector(), new Transform());
        Transform effectorRelative = lastAbsolute.copy().invert().mul(effectorAbsolute);
        Transform offset = offsetTransform(chain.definition().effectorOffset());
        if (!rootParent.transform().isFinite() || !effectorRelative.transform().isFinite()
                || !offset.transform().isFinite()) {
            throw new IllegalArgumentException("chain capture produced non-finite geometry");
        }
        int[] dofJoints = new int[offsets[count]];
        for (int joint = 0; joint < count; joint++) {
            java.util.Arrays.fill(dofJoints, offsets[joint], offsets[joint + 1], joint);
        }
        return new DlsChainKinematics(offsets[count], offsets, dofJoints, models, baseLocals,
                linkBones, rootParent, effectorRelative, offset);
    }

    /** 单位：无。旧单轴 API 的兼容别名，返回活动变量总数。 */
    @Deprecated
    public int hingeCount() {
        return dofCount;
    }

    public int dofCount() { return dofCount; }

    public int translationCount() {
        int count = 0;
        for (JointDofModel model : models) { count += model.translationCount(); }
        return count;
    }

    public boolean isTranslation(int variable) {
        int joint = dofJoints[variable];
        return models[joint].isTranslation(variable - jointOffsets[joint]);
    }

    public int jointCount() { return models.length; }

    int dofOffset(int joint) { return jointOffsets[joint]; }

    /** 单位：block。q 对应的 effector frame 位置（已包含链 effectorOffset）。 */
    public Vector3f effectorPosition(float[] angles, Vector3f destination) {
        return evaluate(angles, new Sample(dofCount)).framePosition(destination);
    }

    /** 单位：无。q 对应的 effector frame 朝向（已包含链 effectorOffset）。 */
    public Quaternionf effectorRotation(float[] angles, Quaternionf destination) {
        return destination.set(evaluate(angles, new Sample(dofCount)).frameRotation());
    }

    /** 单位：block/radian。3×n 行主序位置 Jacobian：旋转列 {@code axis_i × (effectorPosition - pivot_i)}，平移列 axis_i。 */
    public float[] positionJacobian(float[] angles) {
        Sample sample = evaluate(angles, new Sample(dofCount));
        float[] jacobian = new float[3 * dofCount];
        Vector3f lever = new Vector3f();
        for (int index = 0; index < dofCount; index++) {
            lever.set(sample.framePosition(new Vector3f())).sub(sample.pivot(index));
            Vector3f column = isTranslation(index) ? new Vector3f(sample.axis(index))
                    : sample.axis(index).cross(lever, new Vector3f());
            jacobian[index] = column.x;
            jacobian[dofCount + index] = column.y;
            jacobian[2 * dofCount + index] = column.z;
        }
        return jacobian;
    }

    /** 单位：无。3×n 行主序旋转 Jacobian，旋转列就是 solve-space 关节轴，平移列为零。 */
    public float[] orientationJacobian(float[] angles) {
        Sample sample = evaluate(angles, new Sample(dofCount));
        float[] jacobian = new float[3 * dofCount];
        for (int index = 0; index < dofCount; index++) {
            if (isTranslation(index)) { continue; }
            Vector3f axis = sample.axis(index);
            jacobian[index] = axis.x;
            jacobian[dofCount + index] = axis.y;
            jacobian[2 * dofCount + index] = axis.z;
        }
        return jacobian;
    }

    /** 单位：radian/block。旋转把每个角选择为最接近 seed 的等价分支并投影进硬限位；平移直接夹紧区间。 */
    public float[] project(float[] angles, float[] seeds) {
        requireAngles(angles);
        Objects.requireNonNull(seeds, "seeds");
        if (seeds.length != dofCount) {
            throw new IllegalArgumentException("seeds length must equal compiled DOF count");
        }
        float[] projected = new float[dofCount];
        for (int index = 0; index < dofCount; index++) {
            int joint = dofJoints[index];
            projected[index] = models[joint].projectAngle(index - jointOffsets[joint], angles[index],
                    Float.isFinite(seeds[index]) ? seeds[index] : 0f);
        }
        return projected;
    }

    /** 单位：radian/block。当前候选姿态对应的旋转与平移变量，按 seed 选支并投影。 */
    float[] currentAngles(IkPoseAccess pose, float[] seeds) {
        float[] angles = new float[dofCount];
        float[] reference = new float[dofCount];
        for (int i = 0; i < dofCount; i++) {
            reference[i] = seeds != null && i < seeds.length && Float.isFinite(seeds[i]) ? seeds[i] : 0f;
        }
        for (int joint = 0; joint < jointCount(); joint++) {
            Bone bone = linkBones[joint];
            Transform baseLocal = baseLocals[joint].copy();
            Transform correction = pose.readCorrection(bone, new Transform());
            Quaternionf localRotation = new Quaternionf(baseLocal.getRotation()).mul(correction.getRotation()).normalize();
            models[joint].currentAngles(localRotation, reference, angles, jointOffsets[joint]);
            if (models[joint].translation != null) {
                models[joint].translation.extract(baseLocal, correction, angles,
                        jointOffsets[joint] + models[joint].rotationCount());
            }
        }
        return angles;
    }

    JointDofModel model(int index) {
        return models[index];
    }

    Transform baseLocal(int index) {
        return baseLocals[index].copy();
    }

    /** 一次 FK 采样的可复用缓冲；求解器避免每步分配矩阵。 */
    static final class Sample {
        private final Vector3f[] pivots;
        private final Vector3f[] axes;
        private final Vector3f position;
        private final Quaternionf rotation;

        Sample(int dofCount) {
            this.pivots = new Vector3f[dofCount];
            this.axes = new Vector3f[dofCount];
            for (int index = 0; index < dofCount; index++) {
                pivots[index] = new Vector3f();
                axes[index] = new Vector3f();
            }
            this.position = new Vector3f();
            this.rotation = new Quaternionf();
        }

        Vector3f pivot(int index) {
            return pivots[index];
        }

        int pivotCount() {
            return pivots.length;
        }

        Vector3f axis(int index) {
            return axes[index];
        }

        Vector3f framePosition(Vector3f destination) {
            return destination.set(position);
        }

        Quaternionf frameRotation() {
            return new Quaternionf(rotation);
        }
    }

    Sample evaluate(float[] angles, Sample sample) {
        requireAngles(angles);
        Transform absolute = rootParent.copy();
        for (int joint = 0; joint < jointCount(); joint++) {
            Transform parent = models[joint].translation != null ? absolute.copy() : null;
            Quaternionf parentRotation = models[joint].hinge == null ? absolute.getRotation() : null;
            absolute.mul(local(joint, angles));
            for (int index = jointOffsets[joint]; index < jointOffsets[joint + 1]; index++) {
                sample.pivot(index).set(absolute.getPosition());
                if (isTranslation(index)) {
                    parent.applyDirection(sample.axis(index).set(models[joint].parentAxis(
                            index - jointOffsets[joint], angles, jointOffsets[joint])));
                } else if (models[joint].hinge != null) {
                    absolute.getRotation().transform(sample.axis(index).set(models[joint].hinge.localAxis()));
                } else {
                    parentRotation.transform(sample.axis(index).set(models[joint].parentAxis(
                            index - jointOffsets[joint], angles, jointOffsets[joint])));
                }
                if (!isTranslation(index)) { sample.axis(index).normalize(); }
            }
        }
        Transform effector = absolute.copy().mul(effectorRelative);
        Transform frame = effector.mul(effectorOffset);
        sample.position.set(frame.getPosition());
        sample.rotation.set(frame.getRotation());
        return sample;
    }

    private Transform local(int index, float[] angles) {
        return baseLocals[index].copy().mul(models[index].correction(baseLocals[index], angles, jointOffsets[index]));
    }

    /** Largest per-joint L2 parameter rotation increment; one-axis joints use the original abs path. */
    double maxRotationIncrement(double[] delta) {
        double largest = 0d;
        for (int joint = 0; joint < jointCount(); joint++) {
            int begin = jointOffsets[joint], end = begin + models[joint].rotationCount();
            if (begin == end) { continue; }
            double length = Math.abs(delta[begin]);
            if (end - begin > 1) {
                double squared = 0d;
                for (int i = begin; i < end; i++) { squared += delta[i] * delta[i]; }
                length = Math.sqrt(squared);
            }
            if (!Double.isFinite(length)) { return Double.POSITIVE_INFINITY; }
            largest = Math.max(largest, length);
        }
        return largest;
    }

    /** Translation parameter L2 increment over the chain, in block, independent of rotations. */
    double maxTranslationIncrement(double[] delta) {
        double squared = 0d;
        for (int joint = 0; joint < jointCount(); joint++) {
            int begin = jointOffsets[joint] + models[joint].rotationCount(), end = jointOffsets[joint + 1];
            for (int i = begin; i < end; i++) { squared += delta[i] * delta[i]; }
        }
        return Math.sqrt(squared);
    }

    private static Transform offsetTransform(cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose offset) {
        Matrix4f matrix = new Matrix4f().translation(offset.position()).rotate(offset.orientation());
        return new Transform().set(matrix);
    }

    private void requireAngles(float[] angles) {
        if (angles == null || angles.length != dofCount) {
            throw new IllegalArgumentException("angles length must equal compiled DOF count");
        }
        for (float angle : angles) {
            if (!Float.isFinite(angle)) {
                throw new IllegalArgumentException("angles must be finite");
            }
        }
    }
}
