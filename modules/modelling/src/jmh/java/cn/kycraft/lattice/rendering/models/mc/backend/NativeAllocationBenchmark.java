package cn.kycraft.lattice.rendering.models.mc.backend;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Mode;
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

/** Native allocation and float staging only. No driver call or GPU transfer is timed. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(value = 1, jvmArgsAppend = {"-Xms256m", "-Xmx256m", "-XX:MaxDirectMemorySize=128m"})
public class NativeAllocationBenchmark {
    @State(Scope.Thread)
    public static class Payload {
        // One RGBA32F texel, 64 bone palette entries, maximum ScriptGpuBuffer write.
        @Param({"16", "9216", "262144"})
        public int bytes;
        private float[] values;
        private ByteBuffer retained;
        private FloatBuffer view;

        @Setup
        public void setup() {
            values = payload(bytes);
            retained = MemoryUtil.memAlloc(bytes);
            view = retained.asFloatBuffer();
        }

        @TearDown
        public void close() {
            MemoryUtil.memFree(retained);
        }
    }

    @State(Scope.Thread)
    public static class StackPayload {
        @Param({"16", "9216"})
        public int bytes;
        private float[] values;

        @Setup
        public void setup() {
            if (bytes > MemoryStack.stackGet().getPointer()) throw new IllegalArgumentException("Insufficient stack space");
            values = payload(bytes);
        }
    }

    private static float[] payload(int bytes) {
        System.out.println("LWJGL allocator " + MemoryUtil.getAllocator().getClass().getName());
        float[] values = new float[bytes / Float.BYTES];
        for (int index = 0; index < values.length; index++) values[index] = index + 0.25f;
        return values;
    }

    // Return the address as a number only. Never read uninitialized or freed storage.
    @Benchmark
    public long rawMalloc(Payload data) {
        long address = MemoryUtil.nmemAllocChecked(data.bytes);
        MemoryUtil.nmemFree(address);
        return address;
    }

    @Benchmark
    public long malloc(Payload data) {
        ByteBuffer bytes = MemoryUtil.memAlloc(data.bytes);
        try {
            return MemoryUtil.memAddress(bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long calloc(Payload data) {
        ByteBuffer bytes = MemoryUtil.memCalloc(data.bytes);
        try {
            return MemoryUtil.memAddress(bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long mallocAndZero(Payload data) {
        ByteBuffer bytes = MemoryUtil.memAlloc(data.bytes);
        try {
            MemoryUtil.memSet(bytes, 0);
            return MemoryUtil.memAddress(bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long stackMalloc(StackPayload data) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            return MemoryUtil.memAddress(stack.malloc(data.bytes));
        }
    }

    @Benchmark
    public long stackRaw(StackPayload data) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            return stack.nmalloc(8, data.bytes);
        }
    }

    // Match ScriptGpuBuffer.write up to the updateRange call. Read back the last two floats.
    private static long write(ByteBuffer bytes, float[] values) {
        bytes.asFloatBuffer().put(values);
        bytes.limit(values.length * Float.BYTES);
        return bytes.getLong(bytes.limit() - Long.BYTES);
    }

    @Benchmark
    public long writeMalloc(Payload data) {
        ByteBuffer bytes = MemoryUtil.memAlloc(data.bytes).order(ByteOrder.nativeOrder());
        try {
            return write(bytes, data.values);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long writeCalloc(Payload data) {
        ByteBuffer bytes = MemoryUtil.memCalloc(data.bytes);
        try {
            return write(bytes, data.values);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long writeMallocAndZero(Payload data) {
        ByteBuffer bytes = MemoryUtil.memAlloc(data.bytes);
        try {
            MemoryUtil.memSet(bytes, 0);
            return write(bytes, data.values);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    @Benchmark
    public long writeStack(StackPayload data) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            return write(stack.malloc(data.bytes), data.values);
        }
    }

    @Benchmark
    public long writeRetained(Payload data) {
        return write(data.retained.clear(), data.values);
    }

    @Benchmark
    public long writeRetainedView(Payload data) {
        data.view.clear().put(data.values);
        return data.retained.getLong(data.bytes - Long.BYTES);
    }

    /** The JVM zeroes this buffer and reclaims it asynchronously through its cleaner. */
    @Benchmark
    public long writeAllocateDirect(Payload data) {
        return write(ByteBuffer.allocateDirect(data.bytes).order(ByteOrder.nativeOrder()), data.values);
    }
}
