package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.PositionRule;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import java.nio.ByteBuffer;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/** Production particle preparation up to uploadBytes(). Each operation covers the entire group. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class ParticleBufferBenchmark {
    @Param({"256", "4096"})
    public int count;
    // Override with -p layout=RANDOM,ORDERED,NEAR_ORDERED,REVERSED to check the sort crossover.
    @Param({"RANDOM"})
    public Layout layout;

    public enum Layout { RANDOM, ORDERED, NEAR_ORDERED, REVERSED }

    private final ParticleDepthSorter sorter = new ParticleDepthSorter();
    private final ParticleGroup group = new ParticleGroup();
    private final Vector3f velocity = new Vector3f(.125f, -2f, .5f);
    private final Vector4f color = new Vector4f(.5f, .7f, .9f, .6f);
    private final float[] attributes = {.1f, 4f, -1.5f, 2f};
    private Transform[] transforms;
    private ParticleInstanceBuffer source;
    private ParticleInstanceBuffer output;
    private ParticleInstanceBuffer ordered;
    private int frame;

    @Setup
    public void setup() {
        Random random = new Random(12345);
        transforms = new Transform[count];
        source = new ParticleInstanceBuffer(count);
        output = new ParticleInstanceBuffer(count);
        for (int i = 0; i < count; i++) {
            transforms[i] = new Transform().translate(random.nextFloat(-16, 16), random.nextFloat(-4, 4),
                    random.nextFloat(-16, 16)).rotate(i % 90, 12, 4, true);
        }
        pack();
        sorter.sortBackToFront(source, 0, 0, 0);
        ordered = new ParticleInstanceBuffer(count);
        ordered.copyFrom(source, sorter);
        if (layout != Layout.RANDOM) {
            // Use the same cloud at a fixed camera, swapping one adjacent pair per 64 for near-order.
            Transform[] original = transforms.clone();
            for (int i = 0; i < count; i++) {
                int rank = layout == Layout.REVERSED ? count - 1 - i : i;
                transforms[i] = original[sorter.indexAt(rank)];
            }
            if (layout == Layout.NEAR_ORDERED) {
                for (int i = 0; i + 1 < count; i += 64) {
                    Transform temp = transforms[i];
                    transforms[i] = transforms[i + 1];
                    transforms[i + 1] = temp;
                }
            }
            pack();
            sorter.sortBackToFront(source, 0, 0, 0);
        }
        for (Transform transform : transforms) {
            group.add(ParticleInstance.builder(transform).velocity(velocity).color(color)
                    .attributes(attributes).build());
        }
    }

    private float cameraX() {
        return layout == Layout.RANDOM ? (++frame & 63) * .125f : 0;
    }

    @Benchmark
    public ByteBuffer pack() {
        source.beginWrite();
        for (int i = 0; i < count; i++) source.put(i + 1L, transforms[i], velocity, color, attributes, true);
        return source.uploadBytes();
    }

    @Benchmark
    public ByteBuffer copy() {
        output.copyFrom(source);
        return output.uploadBytes();
    }

    @Benchmark
    public int sort() {
        sorter.sortBackToFront(source, cameraX(), 0, 0);
        return sorter.indexAt(count / 2);
    }

    @Benchmark
    public ByteBuffer reorder() {
        output.copyFrom(source, sorter);
        return output.uploadBytes();
    }

    @Benchmark
    public ByteBuffer sortAndReorder() {
        return sorter.sortedInstances(source, output, cameraX(), 0, 0).uploadBytes();
    }

    @Benchmark
    public ByteBuffer writeVisible() {
        source.beginWrite();
        group.writeVisible(source, PositionRule.ALL);
        return source.uploadBytes();
    }

    @Benchmark
    public ByteBuffer prepareSorted() {
        source.beginWrite();
        group.writeVisible(source, PositionRule.ALL);
        return sorter.sortedInstances(source, output, cameraX(), 0, 0).uploadBytes();
    }

    @Benchmark
    public ByteBuffer sortedInput() {
        return sorter.sortedInstances(ordered, output, 0, 0, 0).uploadBytes();
    }
}
