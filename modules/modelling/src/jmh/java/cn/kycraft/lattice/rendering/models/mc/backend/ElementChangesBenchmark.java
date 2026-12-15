package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.uml.backend.ElementChanges;
import java.util.BitSet;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/** Includes both writer and reader costs. Three cursors simulate rotating upload slots. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ElementChangesBenchmark {
    @Param({"512", "65536"}) public int count;
    private ElementChanges changes;
    private BitSet dirty;
    private BitSet result;
    private final long[] versions = new long[3];
    private int slot;
    private int step;

    @Setup public void setup() {
        changes = new ElementChanges(count);
        dirty = new BitSet(count);
        result = new BitSet(count);
    }

    @Benchmark public BitSet scattered() {
        markScattered();
        versions[0] = changes.collectSince(versions[0], result);
        return result;
    }

    @Benchmark public BitSet rotating() {
        markScattered();
        slot = (slot + 1) % versions.length;
        versions[slot] = changes.collectSince(versions[slot], result);
        return result;
    }

    @Benchmark public ElementChanges initialUpload() {
        ElementChanges initial = new ElementChanges(count);
        dirty.set(0, count);
        initial.mark(dirty);
        return initial;
    }

    @Benchmark public BitSet delayed() {
        for (int i = 0; i < 6; i++) markScattered();
        versions[0] = changes.collectSince(versions[0], result);
        return result;
    }

    @Benchmark public BitSet fragmented() {
        dirty.clear();
        for (int i = 0; i < count; i += 2) dirty.set(i);
        changes.mark(dirty);
        versions[0] = changes.collectSince(versions[0], result);
        return result;
    }

    @Benchmark public BitSet partial() {
        dirty.clear();
        dirty.set(count / 4, count * 3 / 4);
        changes.mark(dirty);
        versions[0] = changes.collectSince(versions[0], result);
        return result;
    }

    @Benchmark public BitSet rotatingRange() {
        dirty.clear();
        step = (step + 1) % (count - 128);
        dirty.set(step, step + 128);
        changes.mark(dirty);
        slot = (slot + 1) % versions.length;
        versions[slot] = changes.collectSince(versions[slot], result);
        return result;
    }

    @Benchmark public BitSet full() {
        dirty.set(0, count);
        changes.mark(dirty);
        versions[0] = changes.collectSince(versions[0], result);
        return result;
    }

    private void markScattered() {
        dirty.clear();
        step = (step + 1) % (count / 8);
        for (int i = step; i < count; i += count / 8) dirty.set(i);
        changes.mark(dirty);
    }
}
