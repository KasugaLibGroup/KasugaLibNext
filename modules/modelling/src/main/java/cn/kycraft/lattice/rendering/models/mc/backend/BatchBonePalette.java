package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.BitSet;
import java.util.List;

/** One complete CPU snapshot per draw chunk. An actor may occupy multiple distinct ranges. */
final class BatchBonePalette implements AutoCloseable {
    private static final int FLOATS = BonePalettePacker.FLOATS_PER_BONE;
    private static final int STRIDE = FLOATS * Float.BYTES;

    interface Item {
        @Nullable BoneTransformTBO bones();
    }

    interface Upload {
        int upload(ByteBuffer snapshot, @Nullable BitSet dirty, int elementBytes);
    }

    private final Upload upload;
    private final BitSet dirty = new BitSet();
    private BoneTransformTBO[] sources;
    private int[] offsets;
    private long[] versions;
    private ByteBuffer snapshot;
    private FloatBuffer floats;
    private int texture;
    private boolean valid;

    BatchBonePalette(Upload upload) {
        this.upload = upload;
    }

    int offset(int item) { return offsets[item]; }
    boolean hasPalette(int item) { return sources[item] != null; }

    int update(List<? extends Item> items, boolean force) {
        boolean rebuild = force || !valid || sources.length != items.size();
        // Publish the snapshot and its versions together, only after a successful upload.
        // A partial copy, failed device write or failed texture binding forces a full retry.
        valid = false;
        dirty.clear();
        if (!rebuild) {
            for (int i = 0; i < sources.length; i++) {
                BoneTransformTBO source = active(items.get(i));
                if (source != sources[i] || (source != null && source.getBoneCount() != offsets[i + 1] - offsets[i])) {
                    rebuild = true;
                    break;
                }
                if (source != null && source.getSkeletonVersion() != versions[i]) {
                    if (copy(i, source, true)) dirty.set(offsets[i], offsets[i + 1]);
                }
            }
        }
        if (rebuild) rebuild(items);
        if (rebuild || !dirty.isEmpty()) texture = upload.upload(snapshot, rebuild ? null : dirty, STRIDE);
        valid = true;
        return texture;
    }

    private static @Nullable BoneTransformTBO active(Item item) {
        BoneTransformTBO source = item.bones();
        return source != null && source.isValid() ? source : null;
    }

    private void rebuild(List<? extends Item> items) {
        int count = items.size();
        if (sources == null || sources.length != count) {
            sources = new BoneTransformTBO[count];
            offsets = new int[count + 1];
            versions = new long[count];
        }
        int total = 0;
        for (int i = 0; i < count; i++) {
            BoneTransformTBO source = active(items.get(i));
            sources[i] = source;
            if (source != null) total = Math.addExact(total, source.getBoneCount());
            offsets[i + 1] = total;
        }
        int bytes = Math.multiplyExact(total, STRIDE);
        if (snapshot == null || snapshot.capacity() < bytes) {
            ByteBuffer next = MemoryUtil.memAlloc(Math.max(Float.BYTES, bytes));
            if (snapshot != null) MemoryUtil.memFree(snapshot);
            snapshot = next;
            floats = snapshot.asFloatBuffer();
        }
        snapshot.limit(bytes);
        for (int i = 0; i < count; i++) {
            if (sources[i] != null) copy(i, sources[i], false);
        }
    }

    private boolean copy(int item, BoneTransformTBO source, boolean compare) {
        int length = (offsets[item + 1] - offsets[item]) * FLOATS;
        FloatBuffer data = source.getUploadCache();
        if (data.limit() < length) data = data.duplicate().clear();
        versions[item] = source.getSkeletonVersion();
        int start = offsets[item] * FLOATS;
        // A new evaluation can publish the same rigid pose. FloatBuffer.equals
        // would conflate signed zeros and distinct NaN payloads in the shader ABI.
        if (compare && matches(data, start, length)) return false;
        floats.put(start, data, 0, length);
        return true;
    }

    private boolean matches(FloatBuffer data, int start, int length) {
        for (int i = 0; i < length; i++) {
            if (Float.floatToRawIntBits(data.get(i)) != Float.floatToRawIntBits(floats.get(start + i))) return false;
        }
        return true;
    }

    @Override public void close() {
        valid = false;
        if (snapshot != null) MemoryUtil.memFree(snapshot);
        snapshot = null;
        floats = null;
        sources = null;
    }
}
