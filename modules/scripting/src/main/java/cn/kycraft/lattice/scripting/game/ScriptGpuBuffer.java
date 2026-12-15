package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptArray;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;

/** Package-owned RGBA32F texture buffer used by resource-backed shader passes. */
public final class ScriptGpuBuffer implements ReusableScriptHandle, ScriptHostResources.Resource {
    static final int MAX_FLOATS = 65_536;
    private static final int MAX_BUFFERS = 8;
    private static int liveBuffers;
    private final ScriptGame game;
    private final String id;
    private @Nullable TBOBuffer buffer;
    private final int floats;

    ScriptGpuBuffer(ScriptGame game, String id, float[] initial) {
        this.game = game;
        this.id = id;
        acquire();
        floats = initial.length;
        try {
            buffer = new TBOBuffer(() -> 0, (long) initial.length * Float.BYTES, GL15.GL_DYNAMIC_DRAW);
            write(0, initial);
        } catch (RuntimeException failure) {
            if (buffer != null) {
                try { buffer.close(); }
                catch (Exception cleanup) { failure.addSuppressed(cleanup); }
                buffer = null;
            }
            release();
            throw failure;
        }
    }

    @Api public String id() { return id; }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> Map.of("id", id, "floatCount", floats, "vec4Count", floats / 4,
                "closed", isClosed()));
    }

    /** Replace the buffer contents. The supplied count must be a multiple of four. */
    @Api public void set(ScriptValue values, ScriptFunction done) throws ScriptException {
        float[] replacement = values(values);
        game.call(done, () -> {
            if (isClosed()) return false;
            if (replacement.length != floats) throw new IllegalArgumentException("GPU buffer updates must match its float count");
            write(0, replacement);
            return true;
        });
    }

    /** Update complete RGBA32F texels at the zero-based vec4 offset. */
    @Api public void setRange(int vec4Offset, ScriptValue values, ScriptFunction done) throws ScriptException {
        float[] replacement = values(values);
        if (vec4Offset < 0) throw new IllegalArgumentException("GPU buffer offset cannot be negative");
        game.call(done, () -> {
            if (isClosed()) return false;
            long offset = (long) vec4Offset * 4;
            long end = offset + replacement.length;
            if (end > floats) throw new IllegalArgumentException("GPU buffer update exceeds its capacity");
            write(Math.toIntExact(offset), replacement);
            return true;
        });
    }

    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    private void write(int offset, float[] values) {
        ByteBuffer bytes = MemoryUtil.memAlloc(values.length * Float.BYTES).order(ByteOrder.nativeOrder());
        try {
            bytes.asFloatBuffer().put(values);
            bytes.limit(values.length * Float.BYTES);
            buffer.updateRange(bytes, (long) offset * Float.BYTES);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    static float[] values(ScriptValue value) throws ScriptException {
        if (!(value instanceof ScriptArray array)) {
            throw new IllegalArgumentException("GPU buffer data requires 4–65536 numbers in RGBA groups");
        }
        ScriptValue[] elements = array.asArray(MAX_FLOATS);
        try {
            if (elements.length == 0 || elements.length % 4 != 0) {
                throw new IllegalArgumentException("GPU buffer data requires 4–65536 numbers in RGBA groups");
            }
            float[] result = new float[elements.length];
            for (int index = 0; index < result.length; index++) {
                Object entry = elements[index] instanceof ScriptPrimitive primitive ? primitive.getValue() : null;
                if (!(entry instanceof Number number) || !Float.isFinite(number.floatValue())) {
                    throw new IllegalArgumentException("GPU buffer values must be finite numbers");
                }
                result[index] = number.floatValue();
            }
            return result;
        } finally {
            for (ScriptValue element : elements) if (element != null) element.close();
        }
    }

    private static synchronized void acquire() {
        if (liveBuffers >= MAX_BUFFERS) throw new IllegalStateException("All script GPU buffer slots are in use");
        liveBuffers++;
    }

    private static synchronized void release() {
        liveBuffers--;
    }

    TBOBuffer textureBuffer() {
        if (isClosed()) throw new IllegalStateException("GPU buffer is closed: " + id);
        return buffer;
    }

    @Override public boolean isClosed() { return buffer == null || buffer.isClosed(); }

    @Override public void close() {
        TBOBuffer current = buffer;
        if (current == null) return;
        buffer = null;
        try { current.close(); }
        catch (Exception failure) { throw new IllegalStateException("Could not release GPU buffer " + id, failure); }
        finally { release(); }
    }
}
