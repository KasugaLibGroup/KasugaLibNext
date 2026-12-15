package lib.kasuga.rendering.models.uml.dynamic.ik;

import java.util.*;
import java.util.function.Supplier;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.compat.IkLegacyAdapter;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.*;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.*;
import lib.kasuga.rendering.models.uml.structure.skeleton.SkeletonDynamics.IkChain;

/** Source-compatible facade; all execution, including diamonds, belongs to IkRuntime. */
@Deprecated
public final class CalikoIkSolver {
    public interface PoseAccess {
        Transform absolute(Bone bone);
        Transform correction(Bone bone);
        Vector3f target(IkChain chain);
        boolean enabled(String chain);
        void refresh(Bone driver, Bone endpoint);
    }
    public record SolveResult(float residual, boolean satisfied) {}

    private final Supplier<Map<String,SolveResult>> results;
    private final Runnable solve;

    private CalikoIkSolver(Supplier<Map<String,SolveResult>> results, Runnable solve) {
        this.results = Objects.requireNonNull(results);
        this.solve = Objects.requireNonNull(solve);
    }

    /** Retains the generated SkeletonInstance.getIkSolver() return type without a second solver. */
    public static CalikoIkSolver facade(Supplier<Map<String,SolveResult>> results, Runnable solve) {
        return new CalikoIkSolver(results,solve);
    }

    /** Standalone old callers also execute through the adapter, registry and runtime. */
    public CalikoIkSolver(Skeleton skeleton, PoseAccess pose) {
        LegacyHost host = new LegacyHost(skeleton,pose);
        this.results = () -> Collections.unmodifiableMap(host.results);
        this.solve = host::solve;
    }
    public Map<String,SolveResult> results() { return results.get(); }
    public void solve() { solve.run(); }

    private static final class LegacyHost implements IkPoseAccess, IkPoseWriter {
        private final Skeleton skeleton;
        private final PoseAccess pose;
        private final IkRuntime runtime;
        private final Map<String,SolveResult> results = new LinkedHashMap<>();
        private final Map<Bone,Transform> base = new IdentityHashMap<>();
        LegacyHost(Skeleton skeleton, PoseAccess pose) {
            this.skeleton = Objects.requireNonNull(skeleton); this.pose = Objects.requireNonNull(pose);
            if (skeleton.getDynamics().ikChains().isEmpty()) { runtime = null; return; }
            var imported = IkLegacyAdapter.importRig(skeleton,skeleton.getDynamics());
            var binding = IkRigBinder.bind(imported.definition(),skeleton,imported.roleBindings());
            runtime = IkRuntime.create(binding.rig().orElseThrow(() ->
                    new IllegalArgumentException("legacy IK binding failed: " + binding.diagnostics())),IkSolverRegistry.defaults());
        }
        void solve() {
            results.clear(); if (runtime == null) return;
            for (Bone bone : skeleton.getBones()) {
                Transform local = bone == skeleton.getRoot() ? bone.getTransform().copy()
                        : pose.absolute(bone.getParent()).invert().mul(pose.absolute(bone));
                base.put(bone,local.mul(pose.correction(bone).invert()));
            }
            for (IkChain chain : skeleton.getDynamics().ikChains()) {
                runtime.setChainEnabled(chain.name(),pose.enabled(chain.name()));
                Vector3f target = pose.target(chain);
                if (target != null && target.isFinite()) runtime.setFrameChainTarget(chain.name(),
                        new IkTargetInput(new IkPose(target,new Quaternionf()),IkTaskMask.forMode(TargetMode.POSITION),
                                IkTaskWeights.forMode(TargetMode.POSITION)));
            }
            runtime.evaluate(this,this); runtime.clearFrameTargets();
            runtime.results().forEach((id,result) -> {
                if (result.positionResidualBlocks().isPresent()) results.put(id,new SolveResult(
                        (float)result.positionResidualBlocks().getAsDouble(),result.status() == IkSolveStatus.SATISFIED));
            });
        }
        public Transform readAbsolute(Bone bone,Transform destination) { return destination.set(pose.absolute(bone)); }
        public Transform readBaseLocal(Bone bone,Transform destination) { return destination.set(base.get(bone)); }
        public Transform readBindLocal(Bone bone,Transform destination) { return destination.set(bone.getTransform()); }
        public Transform readCorrection(Bone bone,Transform destination) { return destination.set(pose.correction(bone)); }
        public void setCorrection(Bone bone,Transform correction) { pose.correction(bone).set(correction); }
        public void refreshFrom(Bone bone) { pose.refresh(bone,bone); }
    }
}
