package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * Synthetic six-HINGE fixture for the DLS acceptance tests.
 *
 * <p>The expected effector pose is produced by {@link #effectorPose(float[])} which only uses
 * explicit {@link Matrix4f}/{@link Quaternionf} rotations and the literal offsets in this file.
 * It never calls {@code HingeJointModel}, {@code DlsChainKinematics} or any production FK, so a
 * mistake in the production joint model cannot make the target agree with the solver.</p>
 */
final class DlsFixtures {

    static final String DLS = "lattice:dls";

    /** Design defaults are 0.000625 block / 0.001745 rad; the fixture asks for a margin. */
    static final float POSITION_TOLERANCE = 2.0e-5f;
    static final float ORIENTATION_TOLERANCE = 2.0e-5f;

    /** Joint frame is identity, bind rotation is identity: q rotates directly about axis. */
    record HingeSpec(Vector3f offset, Vector3f axis, Vector3f reference, float min, float max) {
    }

    static final float[] KNOWN_ANGLES = { 0.35f, -0.45f, 0.65f, 0.4f, -0.3f, 0.25f };

    private static final float LIMIT = 1.5f;
    private static final Vector3f X = new Vector3f(1f, 0f, 0f);
    private static final Vector3f Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3f Z = new Vector3f(0f, 0f, 1f);

    /** Diverse z,y,y,x,y,x axes with non-collinear authored offsets. */
    static final List<HingeSpec> SIX_HINGES = List.of(
            new HingeSpec(new Vector3f(0f, 0f, 0f), new Vector3f(Z), new Vector3f(X), -LIMIT, LIMIT),
            new HingeSpec(new Vector3f(0.8f, 0.1f, 0.15f), new Vector3f(Y), new Vector3f(X), -LIMIT, LIMIT),
            new HingeSpec(new Vector3f(0.12f, 0.85f, -0.18f), new Vector3f(Y), new Vector3f(X), -LIMIT, LIMIT),
            new HingeSpec(new Vector3f(0.9f, -0.12f, 0.2f), new Vector3f(X), new Vector3f(Y), -LIMIT, LIMIT),
            new HingeSpec(new Vector3f(0.15f, 0.8f, 0.12f), new Vector3f(Y), new Vector3f(X), -LIMIT, LIMIT),
            new HingeSpec(new Vector3f(0.82f, 0.16f, -0.14f), new Vector3f(X), new Vector3f(Y), -LIMIT, LIMIT));

    static final Vector3f TIP_OFFSET = new Vector3f(0.2f, 0.35f, 0.65f);
    static final IkPose NONZERO_OFFSET = new IkPose(new Vector3f(0.12f, -0.08f, 0.22f), new Quaternionf());
    static final IkPose IDENTITY_OFFSET = new IkPose(new Vector3f(), new Quaternionf());

    private DlsFixtures() {
    }

    // ------------------------------------------------------------------
    // Skeleton
    // ------------------------------------------------------------------

    record SixRig(Skeleton skeleton, Map<String, Bone> bindings, List<Bone> links, Bone tip, Bone rig) {
    }

    static SixRig sixRig() {
        return sixRig(SIX_HINGES, new Matrix4f());
    }

    /** Same local layout with an extra translate/rotate/positive-uniform-scale on the skeleton root. */
    static SixRig sixRig(List<HingeSpec> hinges, Matrix4f skeletonTransform) {
        Bone rig = RuntimeIkFixtures.bone("rig", 0f, 0f, 0f);
        List<Bone> links = new ArrayList<>(hinges.size());
        for (int index = 0; index < hinges.size(); index++) {
            HingeSpec hinge = hinges.get(index);
            Bone bone = new Bone("j" + (index + 1),
                    new cn.kycraft.lattice.rendering.models.uml.math.Transform().translate(hinge.offset()), null);
            links.add(bone);
        }
        Bone tip = new Bone("tip",
                new cn.kycraft.lattice.rendering.models.uml.math.Transform().translate(TIP_OFFSET), null);
        Bone parent = rig;
        for (Bone link : links) {
            RuntimeIkFixtures.attach(parent, link);
            parent = link;
        }
        RuntimeIkFixtures.attach(parent, tip);
        List<Bone> bones = new ArrayList<>();
        bones.add(rig);
        bones.addAll(links);
        bones.add(tip);
        Skeleton skeleton = new Skeleton(bones.toArray(new Bone[0]), rig,
                new cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor[0], null,
                new cn.kycraft.lattice.rendering.models.uml.math.Transform().set(skeletonTransform));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        for (int index = 0; index < links.size(); index++) {
            bindings.put("j" + (index + 1), links.get(index));
        }
        bindings.put("tip", tip);
        return new SixRig(skeleton, bindings, List.copyOf(links), tip, rig);
    }

    // ------------------------------------------------------------------
    // Definitions
    // ------------------------------------------------------------------

    static List<JointDefinition> sixJoints() {
        return joints(SIX_HINGES);
    }

    static List<JointDefinition> joints(List<HingeSpec> hinges) {
        List<JointDefinition> joints = new ArrayList<>(hinges.size());
        for (int index = 0; index < hinges.size(); index++) {
            HingeSpec hinge = hinges.get(index);
            joints.add(new JointDefinition("j" + (index + 1), JointType.HINGE, JointReference.BIND,
                    new Quaternionf(), hinge.axis(), hinge.reference(), hinge.min(), hinge.max(),
                    null, null, 0f, null, null));
        }
        return joints;
    }

    static SolverSettings dlsSettings(float positionTolerance, float orientationTolerance,
            float maxRotationStep, int totalStepBudget, int iterations, float damping,
            float maxTranslationStep, float characteristicLength, float[] variableScales, String seed) {
        return new SolverSettings(DLS, positionTolerance, orientationTolerance, maxRotationStep,
                totalStepBudget, 0, 0, iterations, damping, maxTranslationStep, characteristicLength,
                variableScales, seed);
    }

    static float[] unitScales(int count) {
        float[] scales = new float[count];
        java.util.Arrays.fill(scales, 1f);
        return scales;
    }

    /** Tuned but ordinary DLS settings for the six-hinge arm. */
    static SolverSettings defaultDls() {
        return dlsSettings(POSITION_TOLERANCE, ORIENTATION_TOLERANCE, 0.6f, 4096, 220, 0.05f, 2f, 1f,
                unitScales(SIX_HINGES.size()), "current");
    }

    static IkAssetDefinition asset(List<JointDefinition> joints, SolverSettings settings, IkPose offset) {
        return asset(joints, settings, offset, "goalTarget");
    }

    static IkAssetDefinition asset(List<JointDefinition> joints, SolverSettings settings, IkPose offset,
            String targetId) {
        List<String> roles = new ArrayList<>();
        for (JointDefinition joint : joints) {
            roles.add(joint.role());
        }
        roles.add("tip");
        ChainDefinition chain = new ChainDefinition("arm", joints.get(0).role(), joints, "tip", offset,
                null, targetId, settings, null, null);
        TargetDefinition target = new TargetDefinition(targetId, TargetMode.POSE, SourceKind.EXTERNAL,
                null, null, null, null, null, null, null);
        return new IkAssetDefinition(1, roles, List.of(chain), List.of(target), List.of());
    }

    static IkAssetDefinition defaultAsset() {
        return asset(sixJoints(), defaultDls(), NONZERO_OFFSET);
    }

    // ------------------------------------------------------------------
    // Targets / inputs
    // ------------------------------------------------------------------

    static IkTargetInput fullPose(IkPose pose) {
        return new IkTargetInput(pose, new IkTaskMask(true, true, true, true, true, true),
                new IkTaskWeights(1f, 1f));
    }

    static IkTargetInput positionOnly(IkPose pose) {
        return new IkTargetInput(pose, new IkTaskMask(true, true, true, false, false, false),
                new IkTaskWeights(1f, 0f));
    }

    static IkTargetInput orientationOnly(IkPose pose) {
        return new IkTargetInput(pose, new IkTaskMask(false, false, false, true, true, true),
                new IkTaskWeights(0f, 1f));
    }

    // ------------------------------------------------------------------
    // Independent oracle
    // ------------------------------------------------------------------

    /**
     * Literal forward kinematics: translate by the authored offset, rotate about the unit axis by q,
     * then the effector tip offset and the chain effector offset. No production type is involved
     * beyond immutable plain values.
     */
    static Matrix4f effectorMatrix(float[] q) {
        Matrix4f matrix = new Matrix4f();
        for (int index = 0; index < SIX_HINGES.size(); index++) {
            HingeSpec hinge = SIX_HINGES.get(index);
            matrix.translate(hinge.offset());
            matrix.rotate(new Quaternionf().rotationAxis(q[index], hinge.axis()));
        }
        matrix.translate(TIP_OFFSET);
        matrix.translate(NONZERO_OFFSET.position());
        matrix.rotate(NONZERO_OFFSET.orientation());
        return matrix;
    }

    static IkPose effectorPose(float[] q) {
        Matrix4f matrix = effectorMatrix(q);
        return new IkPose(matrix.getTranslation(new Vector3f()),
                matrix.getUnnormalizedRotation(new Quaternionf()).normalize());
    }

    /** Same oracle as {@link #effectorPose(float[])} but honours an arbitrary chain effector offset. */
    static IkPose effectorPose(float[] q, IkPose offset) {
        Matrix4f matrix = effectorMatrix(q, offset);
        return new IkPose(matrix.getTranslation(new Vector3f()),
                matrix.getUnnormalizedRotation(new Quaternionf()).normalize());
    }

    static Matrix4f effectorMatrix(float[] q, IkPose offset) {
        Matrix4f matrix = new Matrix4f();
        for (int index = 0; index < SIX_HINGES.size(); index++) {
            HingeSpec hinge = SIX_HINGES.get(index);
            matrix.translate(hinge.offset());
            matrix.rotate(new Quaternionf().rotationAxis(q[index], hinge.axis()));
        }
        matrix.translate(TIP_OFFSET);
        matrix.translate(offset.position());
        matrix.rotate(offset.orientation());
        return matrix;
    }
}
