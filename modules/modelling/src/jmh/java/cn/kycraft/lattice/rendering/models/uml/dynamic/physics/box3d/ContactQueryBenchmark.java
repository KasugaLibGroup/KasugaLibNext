package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Query a fixed snapshot of a dynamic box on separate supports. World setup and stepping are untimed. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class ContactQueryBenchmark {
    @Param({"1", "8", "16"})
    public int supports;
    private int world;
    private long body;
    private long[] ids;
    private float[] values;

    @Setup
    public void setup() {
        NativeBox3D.requireAvailable();
        world = NativeBox3D.createWorld(0f, -10f, 0f, false, true);
        for (int i = 0; i < supports; i++) {
            box(NativeBox3D.STATIC_BODY, 2 * i - supports + 1, -.5f, .5f);
        }
        body = box(NativeBox3D.DYNAMIC_BODY, 0f, .499f, supports);
        NativeBox3D.step(world, 1f / 60f, 4);
        int capacity = NativeBox3D.bodyContactCapacity(body);
        ids = new long[capacity];
        values = new float[capacity * 10];
        int count = NativeBox3D.readBodyContacts(body, ids, values);
        Set<Long> contacted = new HashSet<>();
        for (int i = 0; i < count; i++) contacted.add(ids[i]);
        if (contacted.size() != supports || NativeBox3D.bodyContactSummary(body) != (1L << 32)) {
            throw new IllegalStateException("Missing contacts on test supports");
        }
    }

    private long box(int type, float x, float y, float halfWidth) {
        long id = NativeBox3D.createBody(world, type, x, y, 0f, 0f, 0f, 0f, 1f,
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, false);
        float mass = type == NativeBox3D.DYNAMIC_BODY ? 1f : 0f;
        NativeBox3D.addBoxShape(id, 0f, 0f, 0f, 0f, 0f, 0f, 1f, halfWidth, .5f, .5f,
                mass, .5f, 0f, 0f, -1L, -1L, 0);
        NativeBox3D.finalizeBodyMass(id, mass);
        return id;
    }

    @TearDown
    public void close() {
        NativeBox3D.destroyWorld(world);
    }

    @Benchmark
    public long summary() {
        return NativeBox3D.bodyContactSummary(body);
    }

    @Benchmark
    public int readRetained() {
        return NativeBox3D.readBodyContacts(body, ids, values);
    }

    @Benchmark
    public int readFresh() {
        return NativeBox3D.readBodyContacts(body, new long[ids.length], new float[values.length]);
    }
}
