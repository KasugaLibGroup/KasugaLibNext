package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkParseResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * Programmatic Bone trees and a pose fixture that keeps authored base, bind, correction and FK
 * absolute state separate. Tests can observe that corrections and absolute transforms actually move.
 */
final class RuntimeIkFixtures {

    static final String BENT_ASSET = """
            {
              "format_version": 1,
              "units": {"length": "pixel", "angle": "degree"},
              "roles": ["base", "arm", "tip", "goal"],
              "chains": [{
                "id": "support",
                "root": "base",
                "links": [
                  {"role": "base", "type": "FREE_ROTATION", "reference": "INPUT"},
                  {"role": "arm", "type": "FREE_ROTATION", "reference": "INPUT"}
                ],
                "effector_role": "tip",
                "target_id": "goalTarget",
                "solver": {"algorithm": "lattice:caliko", "outer_passes": 8, "fabrik_iterations": 16,
                           "position_tolerance": 0.01, "orientation_tolerance": 0.1,
                           "max_rotation_step": 45, "total_step_budget": 256}
              }],
              "targets": [{
                "id": "goalTarget", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                "mask": {"px": true, "py": true, "pz": true, "rx": false, "ry": false, "rz": false},
                "weights": {"position": 1, "orientation": 0}
              }],
              "diamonds": []
            }
            """;

    private RuntimeIkFixtures() {
    }

    static Bone bone(String name, float x, float y, float z) {
        return new Bone(name, new Transform().translate(x, y, z), null);
    }

    static void attach(Bone parent, Bone child) {
        Bone[] current = parent.getChildren();
        Bone[] updated = current == null ? new Bone[] { child } : Arrays.copyOf(current, current.length + 1);
        if (current != null) {
            updated[current.length] = child;
        }
        parent.setChildren(updated);
        child.setParent(parent);
    }

    static Skeleton skeleton(Bone root, List<Bone> bones) {
        return new Skeleton(bones.toArray(new Bone[0]), root, new Anchor[0], null, new Transform());
    }

    /**
     * rig identity → base(0,0,0) → arm(0,0,2) → tip(0,1,2), goal(1,1,1.5) sibling of base.
     */
    static BentRig bentRig() {
        return bentRig(new Transform());
    }

    /** 同一 local 骨骼布局，但骨架根带平移/旋转；目标 BONE 来源随之移动。 */
    static BentRig bentRig(Transform skeletonTransform) {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone base = bone("base", 0f, 0f, 0f);
        Bone arm = bone("arm", 0f, 0f, 2f);
        Bone tip = bone("tip", 0f, 1f, 0f);
        Bone goal = bone("goal", 1f, 1f, 1.5f);
        attach(rig, base);
        attach(base, arm);
        attach(arm, tip);
        attach(rig, goal);
        Skeleton skeleton = translatedRotatedSkeleton(rig, List.of(rig, base, arm, tip, goal),
                skeletonTransform);
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("base", base);
        bindings.put("arm", arm);
        bindings.put("tip", tip);
        bindings.put("goal", goal);
        return new BentRig(skeleton, bindings, rig, base, arm, tip, goal);
    }

    record BentRig(Skeleton skeleton, Map<String, Bone> bindings, Bone rig, Bone base, Bone arm,
            Bone tip, Bone goal) {
    }

    static IkAssetDefinition parseBentAsset() {
        IkParseResult result = IkAssetParser.parse(BENT_ASSET);
        if (!result.isSuccess()) {
            throw new IllegalStateException("fixture JSON failed to parse: " + result.diagnostics());
        }
        return result.definition().orElseThrow();
    }

    static Transform transform(float x, float y, float z) {
        return new Transform().translate(x, y, z);
    }

    static Transform rotation(Quaternionf quaternion) {
        return new Transform().mul(new Quaternionf(quaternion));
    }

    static Quaternionf quat(float x, float y, float z) {
        return new Quaternionf().rotationXYZ(x, y, z);
    }

    /**
     * Host pose: separate authored base-locals, bind-locals, IK corrections and FK absolutes.
     * {@link #readAbsolute} copies out of the FK cache; no live map is exposed.
     */
    static final class TestPose implements IkPoseAccess, IkPoseWriter {

        private final Skeleton skeleton;
        private final Map<Bone, Transform> baseLocal = new IdentityHashMap<>();
        private final Map<Bone, Transform> bindLocal = new IdentityHashMap<>();
        private final Map<Bone, Transform> corrections = new IdentityHashMap<>();
        private final Map<Bone, Transform> absolutes = new IdentityHashMap<>();
        private final Transform rootRig;
        private int correctionWrites;
        private int refreshCalls;

        TestPose(Skeleton skeleton) {
            this.skeleton = skeleton;
            this.rootRig = skeleton.getTransform().copy();
            for (Bone bone : skeleton.getBones()) {
                baseLocal.put(bone, bone.getTransform().copy());
                bindLocal.put(bone, bone.getTransform().copy());
                corrections.put(bone, new Transform());
            }
            recomputeAll();
        }

        @Override
        public Transform readAbsolute(Bone bone, Transform destination) {
            return destination.set(requireAbstraction(bone));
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
                throw new IllegalArgumentException("bone is not part of this pose: " + bone.getName());
            }
            correctionWrites++;
            corrections.put(bone, correction.copy());
            recomputeSubtree(bone);
        }

        @Override
        public void refreshFrom(Bone driver) {
            refreshCalls++;
            recomputeSubtree(driver);
        }

        Transform correctionCopy(Bone bone) {
            return require(corrections, bone, "correction").copy();
        }

        Transform absoluteCopy(Bone bone) {
            return requireAbstraction(bone).copy();
        }

        Vector3f absolutePosition(Bone bone) {
            return requireAbstraction(bone).getPosition();
        }

        void setBaseLocal(Bone bone, Transform local) {
            baseLocal.put(bone, local.copy());
            recomputeAll();
        }

        void setCorrectionDirect(Bone bone, Transform correction) {
            corrections.put(bone, correction.copy());
            recomputeSubtree(bone);
        }

        Skeleton skeleton() {
            return skeleton;
        }

        int correctionWrites() {
            return correctionWrites;
        }

        int refreshCalls() {
            return refreshCalls;
        }

        private Transform requireAbstraction(Bone bone) {
            Transform absolute = absolutes.get(bone);
            if (absolute == null) {
                throw new IllegalArgumentException("bone is not part of this pose: " + bone.getName());
            }
            return absolute;
        }

        private static Transform require(Map<Bone, Transform> values, Bone bone, String name) {
            Transform value = values.get(bone);
            if (value == null) {
                throw new IllegalArgumentException(name + " has no entry for bone: " + bone.getName());
            }
            return value;
        }

        private void recomputeAll() {
            Transform local = local(skeleton.getRoot());
            absolutes.put(skeleton.getRoot(), rootRig.copy().mul(local));
            for (Bone bone : skeleton.getBones()) {
                if (bone != skeleton.getRoot()) {
                    recomputeSubtree(bone);
                }
            }
        }

        private void recomputeSubtree(Bone bone) {
            Transform parentAbsolute = bone == skeleton.getRoot()
                    ? rootRig
                    : absolutes.get(bone.getParent());
            if (parentAbsolute == null) {
                throw new IllegalStateException("parent absolute missing for " + bone.getName());
            }
            absolutes.put(bone, parentAbsolute.copy().mul(local(bone)));
            Bone[] children = bone.getChildren();
            if (children != null) {
                for (Bone child : children) {
                    recomputeSubtree(child);
                }
            }
        }

        private Transform local(Bone bone) {
            return require(baseLocal, bone, "baseLocal").copy()
                    .mul(require(corrections, bone, "correction"));
        }
    }

    static List<Bone> bones(Bone... bones) {
        return new ArrayList<>(List.of(bones));
    }

    // ------------------------------------------------------------------
    // Programmatic definitions / extra rigs
    // ------------------------------------------------------------------

    static JointDefinition free(String role) {
        return new JointDefinition(role, JointType.FREE_ROTATION, null, null, null, null,
                0f, 0f, null, null, 0f, null, null);
    }

    static JointDefinition legacyEuler(String role, float[] min, float[] max) {
        return new JointDefinition(role, JointType.LEGACY_EULER, null, null, null, null,
                0f, 0f, min, max, 0f, null, null);
    }

    static JointDefinition hinge(String role) {
        return new JointDefinition(role, JointType.HINGE, null, null,
                new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                (float) -Math.PI / 2f, (float) Math.PI / 2f, null, null, 0f, null, null);
    }

    static JointDefinition hinge(String role, Quaternionf frame, Vector3f axis, Vector3f reference,
            float min, float max) {
        return new JointDefinition(role, JointType.HINGE, null, frame, axis, reference,
                min, max, null, null, 0f, null, null);
    }

    /** Huge tolerances keep runtime projection tests focused on pose legality, not reachability. */
    static SolverSettings hingeSolver(String algorithm) {
        return new SolverSettings(algorithm, 1.0e6f, 1.0e6f, 1f, 256, 0, 0, 0,
                0f, 0f, 0f, new float[0], "");
    }

    static JointDefinition prismatic(String role) {
        return new JointDefinition(role, JointType.PRISMATIC, null, null,
                new Vector3f(0f, 1f, 0f), null, -1f, 1f, null, null, 0f, null, null);
    }

    static TargetDefinition externalTarget(String id) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.EXTERNAL, null,
                null, null, null, null, null, null);
    }

    static TargetDefinition constantTarget(String id) {
        return new TargetDefinition(id, TargetMode.POSITION, SourceKind.CONSTANT, null,
                null, new IkPose(new Vector3f(1f, 1f, 1.5f), new Quaternionf()),
                null, null, null, null);
    }

    static SolverSettings solver(String algorithm) {
        if (algorithm.equals("lattice:caliko")) {
            return SolverSettings.calikoDefaults();
        }
        return new SolverSettings(algorithm, 0.000625f, 0.0017453293f, 0.7853982f, 256,
                8, 16, 0, 0f, 0f, 0f, new float[0], "");
    }

    static ChainDefinition chain(String id, String root, List<JointDefinition> links, String effector,
            JointDefinition terminal, String targetId, SolverSettings solver) {
        return new ChainDefinition(id, root, links, effector, null, terminal, targetId, solver, null, null);
    }

    /** 单链 EXTERNAL 位置资产；运行时目标必须由 mutator 提供。 */
    static IkAssetDefinition externalAsset(String algorithm) {
        return externalAsset(solver(algorithm));
    }

    static IkAssetDefinition externalAsset(SolverSettings solver) {
        return new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"),
                List.of(chain("support", "base", List.of(free("base"), free("arm")), "tip", null,
                        "goalTarget", solver)),
                List.of(externalTarget("goalTarget")),
                List.of());
    }

    static IkAssetDefinition legacyExternalAsset(JointDefinition armJoint) {
        return legacyExternalAsset(armJoint, "lattice:caliko");
    }

    static IkAssetDefinition legacyExternalAsset(JointDefinition armJoint, String algorithm) {
        return new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"),
                List.of(chain("support", "base", List.of(free("base"), armJoint), "tip", null,
                        "goalTarget", solver(algorithm))),
                List.of(externalTarget("goalTarget")),
                List.of());
    }

    static IkTargetInput input(float x, float y, float z) {
        return new IkTargetInput(new IkPose(new Vector3f(x, y, z), new Quaternionf()),
                new IkTaskMask(true, true, true, false, false, false),
                new IkTaskWeights(1f, 0f));
    }

    static IkTargetInput partialInput(float x, float y, float z) {
        return new IkTargetInput(new IkPose(new Vector3f(x, y, z), new Quaternionf()),
                new IkTaskMask(true, false, false, false, false, false),
                new IkTaskWeights(1f, 0f));
    }

    /**
     * 两个互不共享 link、但共用同一 EXTERNAL target 的链；用于共享 target / chain override 隔离。
     */
    static TwoChainRig twoChainRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone aBase = bone("aBase", 0f, 0f, 0f);
        Bone aArm = bone("aArm", 0f, 0f, 2f);
        Bone aTip = bone("aTip", 0f, 1f, 0f);
        Bone bBase = bone("bBase", 0f, 2f, 0f);
        Bone bArm = bone("bArm", 0f, 0f, 2f);
        Bone bTip = bone("bTip", 0f, 1f, 0f);
        attach(rig, aBase);
        attach(aBase, aArm);
        attach(aArm, aTip);
        attach(rig, bBase);
        attach(bBase, bArm);
        attach(bArm, bTip);
        Skeleton skeleton = skeleton(rig, List.of(rig, aBase, aArm, aTip, bBase, bArm, bTip));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("aBase", aBase);
        bindings.put("aArm", aArm);
        bindings.put("aTip", aTip);
        bindings.put("bBase", bBase);
        bindings.put("bArm", bArm);
        bindings.put("bTip", bTip);
        return new TwoChainRig(skeleton, bindings, rig, aBase, aArm, aTip, bBase, bArm, bTip);
    }

    record TwoChainRig(Skeleton skeleton, Map<String, Bone> bindings, Bone rig, Bone aBase, Bone aArm,
            Bone aTip, Bone bBase, Bone bArm, Bone bTip) {
    }

    static IkAssetDefinition twoChainExternalAsset(String algorithm) {
        return new IkAssetDefinition(1,
                List.of("aBase", "aArm", "aTip", "bBase", "bArm", "bTip"),
                List.of(
                        chain("chainA", "aBase", List.of(free("aBase"), free("aArm")), "aTip", null,
                                "shared", solver(algorithm)),
                        chain("chainB", "bBase", List.of(free("bBase"), free("bArm")), "bTip", null,
                                "shared", solver(algorithm))),
                List.of(externalTarget("shared")),
                List.of());
    }

    /**
     * 终结点冲突 rig：chainA 的 terminal 驱动 tipA，chainB 又把 tipA 作为 link 驱动。
     */
    static TerminalConflictRig terminalConflictRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone baseA = bone("baseA", 0f, 0f, 0f);
        Bone armA = bone("armA", 0f, 0f, 2f);
        Bone tipA = bone("tipA", 0f, 1f, 0f);
        Bone endA = bone("endA", 0f, 0f, 1f);
        Bone bEnd = bone("bEnd", 0f, 1f, 0f);
        attach(rig, baseA);
        attach(baseA, armA);
        attach(armA, tipA);
        attach(tipA, endA);
        attach(endA, bEnd);
        Skeleton skeleton = skeleton(rig, List.of(rig, baseA, armA, tipA, endA, bEnd));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("baseA", baseA);
        bindings.put("armA", armA);
        bindings.put("tipA", tipA);
        bindings.put("endA", endA);
        bindings.put("bEnd", bEnd);
        return new TerminalConflictRig(skeleton, bindings);
    }

    record TerminalConflictRig(Skeleton skeleton, Map<String, Bone> bindings) {
    }

    static IkAssetDefinition terminalConflictAsset(String algorithm) {
        JointDefinition terminal = free("tipA");
        return new IkAssetDefinition(1,
                List.of("baseA", "armA", "tipA", "endA", "bEnd"),
                List.of(
                        chain("chainA", "baseA", List.of(free("baseA"), free("armA")), "tipA", terminal,
                                "goalA", solver(algorithm)),
                        chain("chainB", "tipA", List.of(free("tipA"), free("endA")), "bEnd", null,
                                "goalB", solver(algorithm))),
                List.of(constantTarget("goalA"), constantTarget("goalB")),
                List.of());
    }

    static Skeleton translatedRotatedSkeleton(Bone root, List<Bone> bones, Transform skeletonTransform) {
        return new Skeleton(bones.toArray(new Bone[0]), root, new Anchor[0], null,
                skeletonTransform == null ? new Transform() : skeletonTransform);
    }

    /**
     * 单 link rig：base 在 origin，tip 沿 +Z 2 block；绕 Y +90° 可将 tip 转到 (2,0,0)。
     */
    static OneLinkRig oneLinkRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone base = bone("base", 0f, 0f, 0f);
        Bone tip = bone("tip", 0f, 0f, 2f);
        attach(rig, base);
        attach(base, tip);
        Skeleton skeleton = skeleton(rig, List.of(rig, base, tip));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("base", base);
        bindings.put("tip", tip);
        return new OneLinkRig(skeleton, bindings, rig, base, tip);
    }

    record OneLinkRig(Skeleton skeleton, Map<String, Bone> bindings, Bone rig, Bone base, Bone tip) {
    }

    static IkAssetDefinition oneLinkAsset(String algorithm) {
        return new IkAssetDefinition(1,
                List.of("base", "tip"),
                List.of(chain("support", "base", List.of(free("base")), "tip", null,
                        "goalTarget", solver(algorithm))),
                List.of(externalTarget("goalTarget")),
                List.of());
    }

    static IkAssetDefinition oneLinkHingeAsset(String algorithm, JointDefinition joint) {
        return new IkAssetDefinition(1,
                List.of("base", "tip"),
                List.of(chain("support", "base", List.of(joint), "tip", null,
                        "goalTarget", hingeSolver(algorithm))),
                List.of(externalTarget("goalTarget")),
                List.of());
    }

    /** rig → j1 → ... → j6 → tip, ordered base-to-tip with an effector child. */
    static SixHingeRig sixHingeRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone j1 = bone("j1", 0f, 0f, 0f);
        Bone j2 = bone("j2", 0f, 1f, 0f);
        Bone j3 = bone("j3", 0f, 0f, 1f);
        Bone j4 = bone("j4", 1f, 0f, 0f);
        Bone j5 = bone("j5", 0f, 1f, 0f);
        Bone j6 = bone("j6", 0f, 0f, 1f);
        Bone tip = bone("tip", 0f, 1f, 0f);
        j2.setTransform(new Transform().translate(0f, 1f, 0f)
                .mul(new Quaternionf().rotationX(0.2f)));
        j3.setTransform(new Transform().translate(0f, 0f, 1f)
                .mul(new Quaternionf().rotationZ(-0.3f)));
        j4.setTransform(new Transform().translate(1f, 0f, 0f)
                .mul(new Quaternionf().rotationY(0.4f)));
        j6.setTransform(new Transform().translate(0f, 0f, 1f)
                .mul(new Quaternionf().rotationX(0.5f)));
        attach(rig, j1);
        attach(j1, j2);
        attach(j2, j3);
        attach(j3, j4);
        attach(j4, j5);
        attach(j5, j6);
        attach(j6, tip);
        Skeleton skeleton = skeleton(rig, List.of(rig, j1, j2, j3, j4, j5, j6, tip));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        List<Bone> links = List.of(j1, j2, j3, j4, j5, j6);
        for (int index = 0; index < links.size(); index++) {
            bindings.put("j" + (index + 1), links.get(index));
        }
        bindings.put("tip", tip);
        return new SixHingeRig(skeleton, bindings, links, tip);
    }

    record SixHingeRig(Skeleton skeleton, Map<String, Bone> bindings, List<Bone> links, Bone tip) {
    }

    static List<JointDefinition> sixHingeJoints() {
        return List.of(
                hinge("j1", new Quaternionf(), new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f),
                        (float) -Math.PI / 2f, (float) Math.PI / 2f),
                hinge("j2", new Quaternionf().rotationZ(0.4f), new Vector3f(1f, 0f, 0f),
                        new Vector3f(0f, 1f, 0f), (float) -Math.PI / 2f, (float) Math.PI / 2f),
                hinge("j3", new Quaternionf().rotationX(0.3f), new Vector3f(0f, 0f, 1f),
                        new Vector3f(1f, 0f, 0f), -0.2f, 1.2f),
                hinge("j4", new Quaternionf().rotationY(-0.5f), new Vector3f(0f, 1f, 0f),
                        new Vector3f(0f, 0f, 1f), (float) -Math.PI / 2f, (float) Math.PI / 2f),
                hinge("j5", new Quaternionf(), new Vector3f(1f, 0f, 0f), new Vector3f(0f, 0f, 1f),
                        0.3f, 1.0f),
                hinge("j6", new Quaternionf().rotationZ(0.6f), new Vector3f(0f, 0f, 1f),
                        new Vector3f(0f, 1f, 0f), (float) -Math.PI / 2f, (float) Math.PI / 2f));
    }

    static IkAssetDefinition sixHingeAsset(String algorithm, List<JointDefinition> joints) {
        List<String> roles = new ArrayList<>(List.of("j1", "j2", "j3", "j4", "j5", "j6", "tip"));
        return new IkAssetDefinition(1, roles,
                List.of(chain("arm", "j1", joints, "tip", null, "goalTarget",
                        hingeSolver(algorithm))),
                List.of(externalTarget("goalTarget")),
                List.of());
    }

    /** 两个 root pivot 重合、writer 不相交的位置分支，用于验证 diamond 绑定与 runtime 拒绝。 */
    static TwoChainRig diamondRig() {
        Bone rig = bone("rig", 0f, 0f, 0f);
        Bone aBase = bone("aBase", 0f, 0f, 0f);
        Bone aArm = bone("aArm", 0f, 0f, 2f);
        Bone aTip = bone("aTip", 0f, 1f, 0f);
        Bone bBase = bone("bBase", 0f, 0f, 0f);
        Bone bArm = bone("bArm", 0f, 0f, 2f);
        Bone bTip = bone("bTip", 0f, 1f, 0f);
        attach(rig, aBase);
        attach(aBase, aArm);
        attach(aArm, aTip);
        attach(rig, bBase);
        attach(bBase, bArm);
        attach(bArm, bTip);
        Skeleton skeleton = skeleton(rig, List.of(rig, aBase, aArm, aTip, bBase, bArm, bTip));
        Map<String, Bone> bindings = new LinkedHashMap<>();
        bindings.put("aBase", aBase);
        bindings.put("aArm", aArm);
        bindings.put("aTip", aTip);
        bindings.put("bBase", bBase);
        bindings.put("bArm", bArm);
        bindings.put("bTip", bTip);
        return new TwoChainRig(skeleton, bindings, rig, aBase, aArm, aTip, bBase, bArm, bTip);
    }

    static IkAssetDefinition diamondAsset(String algorithm) {
        return new IkAssetDefinition(1,
                List.of("aBase", "aArm", "aTip", "bBase", "bArm", "bTip"),
                List.of(
                        chain("chainA", "aBase", List.of(free("aBase"), free("aArm")), "aTip", null,
                                "goalA", solver(algorithm)),
                        chain("chainB", "bBase", List.of(free("bBase"), free("bArm")), "bTip", null,
                                "goalB", solver(algorithm))),
                List.of(constantTarget("goalA"), constantTarget("goalB")),
                List.of(new cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition(
                        "closure", "chainA", "chainB", 8, 0.01f)));
    }
}
