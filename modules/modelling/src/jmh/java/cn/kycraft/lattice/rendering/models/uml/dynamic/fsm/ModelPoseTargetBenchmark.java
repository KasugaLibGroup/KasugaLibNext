package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTargetRef;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.Continuity;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.FrameInputSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.OutputState;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderFrameToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublication;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.target.ModelPoseTarget;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Measures the render-side write of one precomputed publication, including channel resets. */
@org.openjdk.jmh.annotations.State(Scope.Thread)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ModelPoseTargetBenchmark {
    public enum Workload { EMPTY, ONE_BONE, TWO_BONES, MIXED }

    @Param
    public Workload workload;

    private record Sample(TargetPublication<PoseOutput> publication, RenderSampleContext context) {}

    private final Sample[] samples = new Sample[32];
    private ModelInstance instance;
    private ModelPoseTarget target;
    private int next;

    @Setup
    public void setup() {
        Bone root = new Bone("root", new Transform(), null);
        Bone child = new Bone("child", new Transform(), null);
        child.setParent(root);
        root.setChildren(new Bone[]{child});
        Bone[] bones = {root, child};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        Model model = new Model(new Vertex[0], new Mesh[0], bones, skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
        instance = ModelInstance.forSimulation(model, new Transform());
        target = new ModelPoseTarget(instance);
        for (int i = 0; i < samples.length; i++) {
            double alpha = (i + 0.5) / samples.length;
            RenderSampleContext context = new RenderSampleContext(new RenderFrameToken(i), alpha,
                    FrameInputSnapshot.empty());
            samples[i] = new Sample(new TargetPublication<>(AnimationTargetRef.modelPose(), i + 1,
                    output(i)), context);
        }
    }

    private OutputState<PoseOutput> output(int frame) {
        // Mixed alternates clear, hold, stable interpolation and a bone-set change.
        if (workload == Workload.EMPTY || (workload == Workload.MIXED && frame % 4 == 0)) {
            return new OutputState.Cleared<>("idle");
        }
        boolean two = workload == Workload.TWO_BONES || (workload == Workload.MIXED && frame % 4 == 3);
        PoseOutput current = pose(45f, two);
        if (workload == Workload.MIXED && frame % 4 == 1) {
            return new OutputState.Active<>(null, current, Continuity.HOLD_CURRENT);
        }
        return new OutputState.Active<>(pose(5f, two), current, Continuity.INTERPOLATE);
    }

    private static PoseOutput pose(float angle, boolean two) {
        Pose.Builder pose = new Pose.Builder();
        pose.bone("root", new Transform().rotate(0, angle, 0, true), ApplyMode.REPLACE);
        if (two) pose.bone("child", new Transform().rotate(-angle, 0, 0, true), ApplyMode.REPLACE);
        return new PoseOutput(pose.build());
    }

    @Benchmark
    public long sample() {
        Sample sample = samples[next++];
        if (next == samples.length) next = 0;
        target.sample(sample.publication(), sample.context());
        return instance.getSkeletonInstance().getMutationEpoch();
    }

    @TearDown
    public void close() {
        target.close();
        instance.close();
    }
}
