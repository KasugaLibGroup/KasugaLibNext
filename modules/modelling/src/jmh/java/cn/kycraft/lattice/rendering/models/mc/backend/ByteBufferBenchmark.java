package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import org.lwjgl.system.MemoryUtil;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.TimeUnit;

/** Fixed direct storage. Copy scores are per record, write scores per complete float array. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ByteBufferBenchmark {
    private static final int RECORDS = 64;

    @State(Scope.Thread)
    public static class Copies {
        // Particle instance, packed UML vertex, 64-bone palette.
        @Param({"144", "151", "9216"})
        public int bytes;
        private ByteBuffer source;
        private ByteBuffer output;
        private final ByteBuffer[] retained = new ByteBuffer[RECORDS];
        private final int[] offsets = new int[RECORDS];

        @Setup
        public void setup() {
            source = ByteBuffer.allocateDirect(Math.multiplyExact(bytes, RECORDS));
            output = ByteBuffer.allocateDirect(source.capacity());
            for (int i = 0; i < RECORDS; i++) offsets[i] = ((i * 37 + 5) % RECORDS) * bytes;
            for (int i = 0; i < source.capacity(); i++) source.put(i, (byte) (i * 31 + (i >>> 8)));
        }

        @TearDown
        public void verify() {
            if (source.position() != 0 || output.position() != 0
                    || source.limit() != source.capacity() || output.limit() != output.capacity()) {
                throw new AssertionError("Copy changed the original cursors");
            }
            for (int i = 0; i < RECORDS; i++) {
                if (source.slice(offsets[i], bytes).mismatch(output.slice(i * bytes, bytes)) != -1) {
                    throw new AssertionError("Incorrect copy of record " + i);
                }
            }
        }
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public long duplicateCopy(Copies data) {
        int bytes = data.bytes;
        for (int i = 0; i < RECORDS; i++) {
            int start = data.offsets[i];
            ByteBuffer input = data.source.duplicate().position(start).limit(start + bytes);
            data.output.duplicate().position(i * bytes).put(input);
        }
        return data.output.getLong(data.output.capacity() - Long.BYTES);
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public long sliceCopy(Copies data) {
        int bytes = data.bytes;
        for (int i = 0; i < RECORDS; i++) {
            data.output.slice(i * bytes, bytes).put(data.source.slice(data.offsets[i], bytes));
        }
        return data.output.getLong(data.output.capacity() - Long.BYTES);
    }

    /** Force one view per record to outlive the copy, as a control for escape analysis. */
    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public long retainedSliceCopy(Copies data) {
        int bytes = data.bytes;
        for (int i = 0; i < RECORDS; i++) {
            ByteBuffer input = data.source.slice(data.offsets[i], bytes);
            data.retained[i] = input;
            data.output.slice(i * bytes, bytes).put(input);
        }
        return data.output.getLong(data.output.capacity() - Long.BYTES);
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public long indexedCopy(Copies data) {
        int bytes = data.bytes;
        for (int i = 0; i < RECORDS; i++) {
            data.output.put(i * bytes, data.source, data.offsets[i], bytes);
        }
        return data.output.getLong(data.output.capacity() - Long.BYTES);
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public long nativeCopy(Copies data) {
        int bytes = data.bytes;
        long source = MemoryUtil.memAddress(data.source);
        long output = MemoryUtil.memAddress(data.output);
        for (int i = 0; i < RECORDS; i++) {
            MemoryUtil.memCopy(source + data.offsets[i], output + i * bytes, bytes);
        }
        return data.output.getLong(data.output.capacity() - Long.BYTES);
    }

    /** The palette merge loop of GlobalModelBatcher, without model lookup or driver calls. */
    @State(Scope.Thread)
    public static class Palettes {
        @Param({"1", "64"})
        public int bones;
        private final FloatBuffer[] palettes = new FloatBuffer[RECORDS];
        private FloatBuffer merged;

        @Setup
        public void setup() {
            int floats = bones * BonePalettePacker.FLOATS_PER_BONE;
            merged = MemoryUtil.memAllocFloat(RECORDS * floats);
            for (int i = 0; i < RECORDS; i++) {
                palettes[i] = MemoryUtil.memAllocFloat(floats);
                for (int j = 0; j < floats; j++) palettes[i].put(j, i * floats + j + .5f);
            }
        }

        @TearDown
        public void verify() {
            try {
                int floats = bones * BonePalettePacker.FLOATS_PER_BONE;
                if (merged.position() != 0 || merged.limit() != RECORDS * floats) throw new AssertionError("Merge extent");
                for (int i = 0; i < RECORDS; i++) {
                    if (palettes[i].position() != 0 || palettes[i].mismatch(merged.slice(i * floats, floats)) != -1) {
                        throw new AssertionError("Incorrect merge of palette " + i);
                    }
                }
            } finally {
                for (FloatBuffer palette : palettes) MemoryUtil.memFree(palette);
                MemoryUtil.memFree(merged);
            }
        }
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public FloatBuffer duplicatePalette(Palettes data) {
        FloatBuffer output = data.merged.clear();
        for (FloatBuffer palette : data.palettes) {
            FloatBuffer source = palette.duplicate();
            source.position(0).limit(data.bones * BonePalettePacker.FLOATS_PER_BONE);
            output.put(source);
        }
        return output.flip();
    }

    @Benchmark
    @OperationsPerInvocation(RECORDS)
    public FloatBuffer indexedPalette(Palettes data) {
        FloatBuffer output = data.merged.clear();
        int offset = 0;
        for (FloatBuffer palette : data.palettes) {
            int floats = data.bones * BonePalettePacker.FLOATS_PER_BONE;
            output.put(offset, palette, 0, floats);
            offset += floats;
        }
        return output.position(offset).flip();
    }

    @State(Scope.Thread)
    public static class Writes {
        @Param({"20", "2304"})
        public int floats;
        private float[] values;
        private ByteBuffer output;
        private FloatBuffer view;

        @Setup
        public void setup() {
            values = new float[floats];
            for (int i = 0; i < floats; i++) values[i] = i * .125f - 10.25f;
            output = ByteBuffer.allocateDirect(floats * Float.BYTES).order(ByteOrder.nativeOrder());
            view = output.asFloatBuffer();
        }

        @TearDown
        public void verify() {
            if (output.clear().asFloatBuffer().mismatch(FloatBuffer.wrap(values)) != -1) {
                throw new AssertionError("Incorrect float payload");
            }
        }
    }

    @Benchmark
    public float relativeFloats(Writes data) {
        ByteBuffer output = data.output.clear();
        for (float value : data.values) output.putFloat(value);
        return output.getFloat(output.capacity() - Float.BYTES);
    }

    @Benchmark
    public float indexedFloats(Writes data) {
        ByteBuffer output = data.output;
        for (int i = 0; i < data.values.length; i++) output.putFloat(i * Float.BYTES, data.values[i]);
        return output.getFloat(output.capacity() - Float.BYTES);
    }

    @Benchmark
    public float viewFloats(Writes data) {
        FloatBuffer output = data.view;
        for (int i = 0; i < data.values.length; i++) output.put(i, data.values[i]);
        return data.output.getFloat(data.output.capacity() - Float.BYTES);
    }

    @Benchmark
    public float bulkFloats(Writes data) {
        data.output.asFloatBuffer().put(data.values);
        return data.output.getFloat(data.output.capacity() - Float.BYTES);
    }

    @Benchmark
    public float cachedBulkFloats(Writes data) {
        data.view.put(0, data.values);
        return data.output.getFloat(data.output.capacity() - Float.BYTES);
    }
}
