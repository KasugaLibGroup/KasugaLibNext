package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationClip;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.ClipSampler;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.TransformDefinition;
import org.joml.Vector3f;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The same looping clip advanced by a logic host, a direct sink, or a scoped pose evaluator. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@org.openjdk.jmh.annotations.State(Scope.Thread)
public class ClipTickBenchmark {
    private StateMachine<Object> logic;
    private StateMachine<Object> direct;
    private FsmPoseEvaluator evaluator;
    private Blender lastPose;

    @Setup
    public void setup() {
        TransformDefinition end = new TransformDefinition(new Vector3f(1, 2, 3),
                new Vector3f(0, 60, 0), new Vector3f(1));
        List<AnimationClip.Keyframe> keys = List.of(
                new AnimationClip.Keyframe(0, TransformDefinition.IDENTITY, null),
                new AnimationClip.Keyframe(1, end, null));
        List<AnimationClip.BoneTrack> bones = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            bones.add(new AnimationClip.BoneTrack("bone" + i, keys));
        }
        AnimationClip clip = new AnimationClip(Id.fromNamespaceAndPath("lattice", "bench/loop"),
                1f, bones, List.of(), List.of());
        logic = machine(clip);
        direct = machine(clip);
        direct.setSink(pose -> lastPose = pose);
        evaluator = new FsmPoseEvaluator(machine(clip));
    }

    private static StateMachine<Object> machine(AnimationClip clip) {
        return StateMachine.builder(new Object())
                .layer("base", layer -> layer.initial(layer.state("loop").clip(ClipSampler.INSTANCE, clip, true)))
                .build();
    }

    @Benchmark
    public long logicOnly() {
        logic.tick();
        return logic.tickCount();
    }

    @Benchmark
    public Blender directSink() {
        direct.tick();
        return lastPose;
    }

    @Benchmark
    public PoseOutput evaluatePose() {
        evaluator.advanceTick(1f / 20f);
        return evaluator.currentOutput();
    }
}
