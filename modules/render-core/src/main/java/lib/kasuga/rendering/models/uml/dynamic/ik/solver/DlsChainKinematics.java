package lib.kasuga.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;

/**
 * 单链纯 HINGE 的 FK/Jacobian 数学边界，供 {@link DlsSolver} 和数值测试共用。
 *
 * <pre>
 * L_i(q_i) = baseLocal_i * correction(q_i) = translation/scale_i * R_desired_i(q_i)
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

    private final int hingeCount;
    private final HingeJointModel[] models;
    private final Transform[] baseLocals;
    private final Bone[] linkBones;
    private final Transform rootParent;
    private final Transform effectorRelative;
    private final Transform effectorOffset;

    private DlsChainKinematics(int hingeCount, HingeJointModel[] models, Transform[] baseLocals,
            Bone[] linkBones, Transform rootParent, Transform effectorRelative, Transform effectorOffset) {
        this.hingeCount = hingeCount;
        this.models = models;
        this.baseLocals = baseLocals;
        this.linkBones = linkBones;
        this.rootParent = rootParent;
        this.effectorRelative = effectorRelative;
        this.effectorOffset = effectorOffset;
    }

    /**
     * 单位：无。从候选姿态冻结本步几何。链必须至少一个 link，全部 link 都是 BIND 参考的 HINGE；
     * 不满足时抛出 {@link IllegalArgumentException}，由 runtime/provider 归类为无效输入。
     */
    public static DlsChainKinematics capture(BoundIkChain chain, IkPoseAccess pose) {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(pose, "pose");
        int count = chain.links().size();
        if (count == 0) {
            throw new IllegalArgumentException("chain has no links");
        }
        HingeJointModel[] models = new HingeJointModel[count];
        Transform[] baseLocals = new Transform[count];
        Bone[] linkBones = new Bone[count];
        for (int index = 0; index < count; index++) {
            Bone bone = chain.links().get(index);
            JointDefinition joint = chain.definition().links().get(index);
            models[index] = HingeJointModel.from(pose.readBindLocal(bone, new Transform()), joint);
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
        return new DlsChainKinematics(count, models, baseLocals, linkBones, rootParent, effectorRelative, offset);
    }

    /** 单位：无。链的 HINGE 变量数。 */
    public int hingeCount() {
        return hingeCount;
    }

    /** 单位：block。q 对应的 effector frame 位置（已包含链 effectorOffset）。 */
    public Vector3f effectorPosition(float[] angles, Vector3f destination) {
        return evaluate(angles, new Sample(hingeCount)).framePosition(destination);
    }

    /** 单位：无。q 对应的 effector frame 朝向（已包含链 effectorOffset）。 */
    public Quaternionf effectorRotation(float[] angles, Quaternionf destination) {
        return destination.set(evaluate(angles, new Sample(hingeCount)).frameRotation());
    }

    /** 单位：block/radian。3×n 行主序位置 Jacobian：{@code axis_i × (effectorPosition - pivot_i)}。 */
    public float[] positionJacobian(float[] angles) {
        Sample sample = evaluate(angles, new Sample(hingeCount));
        float[] jacobian = new float[3 * hingeCount];
        Vector3f lever = new Vector3f();
        for (int index = 0; index < hingeCount; index++) {
            lever.set(sample.framePosition(new Vector3f())).sub(sample.pivot(index));
            Vector3f column = sample.axis(index).cross(lever, new Vector3f());
            jacobian[index] = column.x;
            jacobian[hingeCount + index] = column.y;
            jacobian[2 * hingeCount + index] = column.z;
        }
        return jacobian;
    }

    /** 单位：无。3×n 行主序旋转 Jacobian，每列就是 solve-space 关节轴。 */
    public float[] orientationJacobian(float[] angles) {
        Sample sample = evaluate(angles, new Sample(hingeCount));
        float[] jacobian = new float[3 * hingeCount];
        for (int index = 0; index < hingeCount; index++) {
            Vector3f axis = sample.axis(index);
            jacobian[index] = axis.x;
            jacobian[hingeCount + index] = axis.y;
            jacobian[2 * hingeCount + index] = axis.z;
        }
        return jacobian;
    }

    /** 单位：radian。把每个角选择为最接近 seed 的等价分支并投影进硬限位。 */
    public float[] project(float[] angles, float[] seeds) {
        requireAngles(angles);
        Objects.requireNonNull(seeds, "seeds");
        if (seeds.length != hingeCount) {
            throw new IllegalArgumentException("seeds length must equal hinge count");
        }
        float[] projected = new float[hingeCount];
        for (int index = 0; index < hingeCount; index++) {
            projected[index] = models[index].projectAngle(angles[index],
                    Float.isFinite(seeds[index]) ? seeds[index] : 0f);
        }
        return projected;
    }

    /** 单位：radian。当前候选姿态的局部旋转对应的机械角，按 seed 选支并投影。 */
    float[] currentAngles(IkPoseAccess pose, float[] seeds) {
        float[] angles = new float[hingeCount];
        for (int index = 0; index < hingeCount; index++) {
            Bone bone = linkBones[index];
            Transform baseLocal = baseLocals[index].copy();
            Quaternionf localRotation = new Quaternionf(baseLocal.getRotation())
                    .mul(pose.readCorrection(bone, new Transform()).getRotation())
                    .normalize();
            float seed = seeds != null && index < seeds.length && Float.isFinite(seeds[index])
                    ? seeds[index] : 0f;
            angles[index] = models[index].projectRotation(localRotation, seed);
        }
        return angles;
    }

    HingeJointModel model(int index) {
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

        Sample(int hingeCount) {
            this.pivots = new Vector3f[hingeCount];
            this.axes = new Vector3f[hingeCount];
            for (int index = 0; index < hingeCount; index++) {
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
        for (int index = 0; index < hingeCount; index++) {
            absolute.mul(local(index, angles[index]));
            sample.pivot(index).set(absolute.getPosition());
            absolute.getRotation().transform(sample.axis(index).set(models[index].localAxis()));
            sample.axis(index).normalize();
        }
        Transform effector = absolute.copy().mul(effectorRelative);
        Transform frame = effector.mul(effectorOffset);
        sample.position.set(frame.getPosition());
        sample.rotation.set(frame.getRotation());
        return sample;
    }

    private Transform local(int index, float angle) {
        return baseLocals[index].copy().mul(models[index].correction(baseLocals[index], angle));
    }

    private static Transform offsetTransform(lib.kasuga.rendering.models.uml.dynamic.ik.IkPose offset) {
        Matrix4f matrix = new Matrix4f().translation(offset.position()).rotate(offset.orientation());
        return new Transform().set(matrix);
    }

    private void requireAngles(float[] angles) {
        if (angles == null || angles.length != hingeCount) {
            throw new IllegalArgumentException("angles length must equal hinge count");
        }
        for (float angle : angles) {
            if (!Float.isFinite(angle)) {
                throw new IllegalArgumentException("angles must be finite");
            }
        }
    }
}
