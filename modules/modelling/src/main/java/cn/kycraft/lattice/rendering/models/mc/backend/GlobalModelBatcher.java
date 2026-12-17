package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.LatticeGlobalBatchShaderInstance;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.mc.backend.vbuffer.FencedVertexBuffer;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import cn.kycraft.lattice.rendering.models.uml.backend.FrameResourceCache;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.PolygonOffsetScope;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.TextureUploadRing;
import cn.kycraft.lattice.rendering.models.uml.util.ModelProfiler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

final class GlobalModelBatcher implements AutoCloseable {

    static final int MAX_OBJECTS_PER_BATCH = Short.MAX_VALUE;
    private static final int OBJECT_TEXELS = 9;
    private static final int FLOATS_PER_OBJECT = OBJECT_TEXELS * 4;
    private static final int MAX_MERGE_GAP = 64;
    // Small runs inside a mixed batch would save little vertex data at the cost of extra draws.
    private static final int MIN_MIXED_BATCH_BYTES_SAVED = 16 * 1024;

    private final Map<BatchKey, List<BatchItem>> submissions = new LinkedHashMap<>();
    private final SubmissionSnapshots snapshots = new SubmissionSnapshots();
    private final FrameResourceCache<CacheKey, BatchBuffer> buffers = new FrameResourceCache<>(BatchBuffer::close);
    private final Set<BackendInstance> preparedInstances = Collections.newSetFromMap(new IdentityHashMap<>());

    private Matrix4f modelViewMatrix;
    private Matrix4f projectionMatrix;
    private boolean collecting;
    private boolean instancingAvailable;
    private int textureBufferLimitTexels;

    void beginFrame() {
        buffers.beginFrame();
    }

    void endFrame() {
        buffers.endFrame();
    }

    void begin(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        RenderSystem.assertOnRenderThread();
        if (!buffers.isFrameOpen()) beginFrame();
        clearSubmissions();
        this.modelViewMatrix = new Matrix4f(modelViewMatrix);
        this.projectionMatrix = new Matrix4f(projectionMatrix);
        if (textureBufferLimitTexels == 0) {
            textureBufferLimitTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        }
        instancingAvailable = RenderState.GLOBAL_BATCH_SHADER_INSTANCE instanceof LatticeGlobalBatchShaderInstance shader
                && shader.getUniform("ksg_Instanced") != null;
        collecting = true;
    }

    boolean isCollecting() {
        return collecting;
    }

    boolean submit(BackendInstance instance, ModelRenderPass pass, Matrix4f pose, Matrix3f normal,
                   float emissiveStrength, float ambientLightEnhancement) {
        if (!canBatch(instance, pass)) return false;
        BatchKey key = new BatchKey(pass, instance.getMeshMode(pass),
                Float.floatToIntBits(emissiveStrength),
                Float.floatToIntBits(ambientLightEnhancement), instance.getModel().getDepthBias(),
                instance.lighting());
        FlatModelData data = instance.getData(pass);
        submissions.computeIfAbsent(key, ignored -> new ArrayList<>())
                .add(snapshots.capture(instance, pose, normal, data.getLightmap(),
                        data.getOverlay(), data.getBrightness()));
        return true;
    }

    private boolean canBatch(BackendInstance instance, ModelRenderPass pass) {
        // Conventional source-over transparency must retain its sorted draw
        // boundaries; merging it into this VBO would make order unrecoverable.
        if (pass == ModelRenderPass.TRANSLUCENT) return false;
        if (!collecting || textureBufferLimitTexels < OBJECT_TEXELS) return false;
        return instance.hasPass(pass) && requiredBoneTexels(instance) <= textureBufferLimitTexels;
    }

    private static int requiredBoneTexels(BackendInstance instance) {
        BoneTransformTBO tbo = instance.getBoneTransformTBO();
        if (instance.usesCpuSkinning() || tbo == null) return 0;
        return Math.multiplyExact(tbo.getBoneCount(), BonePalettePacker.FLOATS_PER_BONE / 4);
    }

    DrawStats flush() {
        DrawStats stats = new DrawStats();
        if (!collecting) return stats;
        collecting = false;
        long profileStart = 0;
        snapshots.beginFlush();
        try {
            profileStart = ModelProfiler.start();
            for (Map.Entry<BatchKey, List<BatchItem>> entry : submissions.entrySet()) {
                drawBatch(entry.getValue(), entry.getKey(), stats);
            }
        } finally {
            submissions.clear();
            snapshots.endFlush();
            if (profileStart != 0) {
                ModelProfiler.record("Rendering.globalBatch", profileStart,
                        "objects=" + stats.objects + ", draws=" + stats.draws
                                + ", instancedObjects=" + stats.instancedObjects + ", instancedDraws=" + stats.instancedDraws
                                + ", vertices=" + stats.vertices + ", geometryVertices=" + stats.geometryVertices
                                + ", cachedBuffers=" + buffers.size());
            }
        }
        return stats;
    }

    private void drawBatch(List<BatchItem> items, BatchKey key, DrawStats stats) {
        try {
            // The native shader takes packed light and overlay from the instance texture.
            items.removeIf(item -> {
                BackendInstance instance = item.instance();
                if (preparedInstances.add(instance)) {
                    return !instance.prepareForGlobalBatch(key.pass(), !instancingAvailable);
                }
                return !instance.hasPass(key.pass());
            });

            int chunk = 0;
            int mergedStart = 0;
            for (int start = 0; instancingAvailable && start + 1 < items.size();) {
                int end = instanceRunEnd(items, key.pass(), start);
                FlatModelData geometry = items.get(start).instance().getData(key.pass());
                if (shouldInstance(end - start, items.size(), geometry.getBuffer().capacity())) {
                    chunk = drawRange(items, key, mergedStart, start, chunk, null, stats);
                    chunk = drawRange(items, key, start, end, chunk, geometry, stats);
                    mergedStart = end;
                }
                start = end;
            }
            drawRange(items, key, mergedStart, items.size(), chunk, null, stats);
            for (BackendInstance instance : preparedInstances) instance.clearBatchDirtyVertices(key.pass());
        } finally {
            preparedInstances.clear();
        }
    }

    static boolean shouldInstance(int count, int itemCount, int meshBytes) {
        if (count < 2) return false;
        return count == itemCount || (long) (count - 1) * meshBytes >= MIN_MIXED_BATCH_BYTES_SAVED;
    }

    private static int instanceRunEnd(List<BatchItem> items, ModelRenderPass pass, int start) {
        BackendInstance first = items.get(start).instance();
        int end = start + 1;
        if (first.usesCpuSkinning()) return end;
        FlatModelData geometry = first.getData(pass);
        // Preserve primitive order for coplanar OPAQUE/MASK draws within this batch.
        while (end < items.size()) {
            BackendInstance next = items.get(end).instance();
            if (next.usesCpuSkinning() || next.getModel().getModel() != first.getModel().getModel()
                    || !next.getData(pass).shareBatchGeometry(geometry)) break;
            end++;
        }
        return end;
    }

    private int drawRange(List<BatchItem> items, BatchKey key, int from, int end, int chunk,
                          @Nullable FlatModelData geometry, DrawStats stats) {
        // Split the instance/bone textures at the hardware limit while reusing the first draw's VBO.
        FencedVertexBuffer shared = null;
        while (from < end) {
            int to = nextChunkEnd(end, from, textureBufferLimitTexels,
                    index -> requiredBoneTexels(items.get(index).instance()));
            CacheKey cacheKey = new CacheKey(key, chunk++, geometry != null);
            BatchBuffer buffer = buffers.acquire(cacheKey, BatchBuffer::new);
            try {
                if (geometry != null && shared == null) {
                    shared = buffer.uploadSharedGeometry(geometry, key.mode());
                }
                buffer.draw(items.subList(from, to), key, shared, modelViewMatrix, projectionMatrix);
            } catch (RuntimeException | Error failure) {
                // A failed upload can leave only part of a cached draw initialized.
                buffer.layout.clear();
                throw failure;
            }
            int count = to - from;
            stats.objects += count;
            stats.draws++;
            if (shared != null) {
                stats.instancedObjects += count;
                stats.instancedDraws++;
            }
            int vertices = buffer.vertexCount;
            stats.geometryVertices += vertices;
            stats.vertices += shared == null ? vertices : (long) vertices * count;
            from = to;
        }
        return chunk;
    }

    static int nextChunkEnd(int itemCount, int from, int textureLimitTexels,
                            IntUnaryOperator boneTexelsAt) {
        int maxObjects = Math.min(MAX_OBJECTS_PER_BATCH, textureLimitTexels / OBJECT_TEXELS);
        int to = from;
        long boneTexels = 0;
        while (to < itemCount && to - from < maxObjects) {
            int itemBoneTexels = boneTexelsAt.applyAsInt(to);
            if (itemBoneTexels < 0) {
                throw new IllegalArgumentException("Bone texture size cannot be negative");
            }
            if (itemBoneTexels > textureLimitTexels) break;
            if (to > from && boneTexels + itemBoneTexels > textureLimitTexels) break;
            boneTexels += itemBoneTexels;
            to++;
        }
        if (to == from) {
            throw new IllegalStateException("A global batch item exceeds the texture-buffer limit");
        }
        return to;
    }

    @Override
    public void close() {
        try {
            buffers.close();
        } finally {
            clearSubmissions();
            snapshots.close();
        }
    }

    private void clearSubmissions() {
        submissions.clear();
        snapshots.reset();
    }

    static record BatchKey(ModelRenderPass pass, VertexFormat.Mode mode,
                            int emissiveBits, int ambientLightEnhancementBits, DepthBias depthBias,
                            ModelLighting lighting) {
        BatchKey(ModelRenderPass pass, VertexFormat.Mode mode, int emissiveBits,
                 int ambientLightEnhancementBits, DepthBias depthBias) {
            this(pass, mode, emissiveBits, ambientLightEnhancementBits, depthBias, ModelLighting.PBR);
        }

        float emissiveStrength() {
            return Float.intBitsToFloat(emissiveBits);
        }

        float ambientLightEnhancement() {
            return Float.intBitsToFloat(ambientLightEnhancementBits);
        }
    }

    private record CacheKey(BatchKey key, int chunk, boolean instanced) {}

    /** Retain only bounded CPU storage between passes, never model instances or caller matrices. */
    static final class SubmissionSnapshots {
        static final int MAX_RETAINED = 2048;
        private final List<BatchItem> retained = new ArrayList<>();
        private int used;
        private int flushDepth;
        private boolean closed;

        BatchItem capture(BackendInstance instance, Matrix4f pose, Matrix3f normal,
                          int light, int overlay, float brightness) {
            if (closed || flushDepth != 0 || used == MAX_RETAINED) {
                // Overflow and views invoked from draw callbacks use one-shot snapshots.
                // A nested view must not replace matrices used by the outer flush.
                return new BatchItem().capture(instance, pose, normal, light, overlay, brightness);
            }
            if (used == retained.size()) retained.add(new BatchItem());
            return retained.get(used++).capture(instance, pose, normal, light, overlay, brightness);
        }

        void beginFlush() { flushDepth++; }

        void endFlush() {
            flushDepth--;
            reset();
        }

        void reset() {
            if (flushDepth != 0) return;
            for (int i = 0; i < used; i++) retained.get(i).instance = null;
            used = 0;
            if (closed) retained.clear();
        }

        void close() {
            closed = true;
            reset();
        }
    }

    static final class BatchItem implements BatchBonePalette.Item {
        private BackendInstance instance;
        private final Matrix4f pose = new Matrix4f();
        private final Matrix3f normal = new Matrix3f();
        private int light;
        private int overlay;
        private float brightness;

        private BatchItem capture(BackendInstance instance, Matrix4f pose, Matrix3f normal,
                                  int light, int overlay, float brightness) {
            this.instance = instance;
            this.pose.set(pose);
            this.normal.set(normal);
            this.light = light;
            this.overlay = overlay;
            this.brightness = brightness;
            return this;
        }

        BackendInstance instance() { return instance; }
        Matrix4f pose() { return pose; }
        Matrix3f normal() { return normal; }
        int light() { return light; }
        int overlay() { return overlay; }
        float brightness() { return brightness; }

        @Override public @Nullable BoneTransformTBO bones() {
            return instance.usesCpuSkinning() ? null : instance.getBoneTransformTBO();
        }
    }

    static final class DrawStats {
        int objects;
        int draws;
        int instancedObjects;
        int instancedDraws;
        long vertices;
        long geometryVertices;
    }

    /** The last complete instance texture for this chunk. No retained actor or matrix references. */
    static final class InstanceTable implements AutoCloseable {
        private final ToIntFunction<FloatBuffer> upload;
        private final float[] row = new float[FLOATS_PER_OBJECT];
        private final float[] normal = new float[9];
        private FloatBuffer data;
        private int texture;
        private int uploadedFloats = -1;

        InstanceTable(ToIntFunction<FloatBuffer> upload) {
            this.upload = upload;
        }

        int update(List<BatchItem> items, BatchBonePalette bones) {
            int length = Math.multiplyExact(items.size(), FLOATS_PER_OBJECT);
            boolean changed = length != uploadedFloats;
            // A failed pack or upload must never validate a partially overwritten table.
            uploadedFloats = -1;
            if (data == null || data.capacity() < length) {
                FloatBuffer next = MemoryUtil.memAllocFloat(length);
                if (data != null) MemoryUtil.memFree(data);
                data = next;
            }
            data.clear().limit(length);
            for (int i = 0; i < items.size(); i++) {
                pack(items.get(i), bones.offset(i), bones.hasPalette(i));
                int start = i * FLOATS_PER_OBJECT;
                if (!changed && matches(start)) continue;
                changed = true;
                data.put(start, row);
            }
            if (changed) texture = upload.applyAsInt(data);
            uploadedFloats = length;
            return texture;
        }

        private boolean matches(int start) {
            for (int j = 0; j < row.length; j++) {
                if (Float.floatToRawIntBits(data.get(start + j)) != Float.floatToRawIntBits(row[j])) return false;
            }
            return true;
        }

        private void pack(BatchItem item, int offset, boolean hasPalette) {
            item.pose().get(row);
            item.normal().get(normal);
            // Three padded columns. The four padding entries in row remain zero.
            for (int i = 0; i < 3; i++) System.arraycopy(normal, i * 3, row, 16 + i * 4, 3);
            row[28] = item.brightness();
            row[29] = offset;
            row[30] = hasPalette ? 1f : 0f;
            row[32] = item.light() & 0xffff;
            row[33] = item.light() >>> 16;
            row[34] = item.overlay() & 0xffff;
            row[35] = item.overlay() >>> 16;
        }

        @Override public void close() {
            if (data != null) MemoryUtil.memFree(data);
            data = null;
            uploadedFloats = -1;
        }
    }

    private static final class BatchBuffer implements AutoCloseable {

        private final List<FlatModelData> layout = new ArrayList<>();
        private final List<Integer> vertexOffsets = new ArrayList<>();
        private long[] contentVersions;

        private FencedVertexBuffer vertexBuffer;
        private ByteBuffer mergedVertices;
        private int vertexCount;
        private Object sharedGeometry;

        private final TextureUploadRing instanceBuffers = new TextureUploadRing();
        private int instanceTextureId;
        private final TextureUploadRing boneBuffers = new TextureUploadRing();
        private final BatchBonePalette bones = new BatchBonePalette(boneBuffers::upload);
        private int boneTextureId;
        private final InstanceTable instances = new InstanceTable(instanceBuffers::upload);
        private final BitSet mergedDirty = new BitSet();

        FencedVertexBuffer uploadSharedGeometry(FlatModelData data, VertexFormat.Mode mode) {
            Object geometry = data.getBatchGeometry();
            if (vertexBuffer == null) {
                vertexBuffer = new FencedVertexBuffer(RenderState.UML_VERTEX_FORMAT, mode, MAX_MERGE_GAP);
            }
            if (sharedGeometry != geometry) {
                vertexBuffer.upload(data.getBuffer().duplicate().clear(), null, true);
                sharedGeometry = geometry;
            }
            return vertexBuffer;
        }

        void draw(List<BatchItem> items, BatchKey key, @Nullable FencedVertexBuffer shared,
                  Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
            RenderSystem.assertOnRenderThread();
            this.entryPass = key.pass();

            boolean rebuilt = !matchesLayout(items);
            if (rebuilt) rebuildLayout(items);
            if (shared != null) {
                vertexCount = items.getFirst().instance().getData(entryPass).getVertexCount();
            } else if (rebuilt) {
                rebuildVertices(items, key.mode());
            } else {
                updateDirtyVertices(items);
            }

            boneTextureId = bones.update(items, rebuilt);
            instanceTextureId = instances.update(items, bones);
            FencedVertexBuffer geometry = shared == null ? vertexBuffer : shared;
            drawBuffer(key, geometry, shared == null ? 0 : items.size(), modelViewMatrix, projectionMatrix);
        }

        private boolean matchesLayout(List<BatchItem> items) {
            if (layout.size() != items.size()) return false;
            for (int i = 0; i < layout.size(); i++) {
                BackendInstance instance = items.get(i).instance();
                FlatModelData data = instance.getData(entryPass);
                if (layout.get(i) != data) return false;
            }
            return true;
        }

        private ModelRenderPass entryPass;

        private void rebuildLayout(List<BatchItem> items) {
            layout.clear();
            for (BatchItem item : items) layout.add(item.instance().getData(entryPass));
        }

        private void rebuildVertices(List<BatchItem> items, VertexFormat.Mode mode) {
            vertexOffsets.clear();
            vertexCount = 0;
            contentVersions = new long[items.size()];
            for (BatchItem item : items) {
                vertexOffsets.add(vertexCount);
                vertexCount += item.instance().getData(entryPass).getVertexCount();
            }
            int vertexSize = RenderState.UML_VERTEX_FORMAT.getVertexSize();
            int byteSize = Math.multiplyExact(vertexCount, vertexSize);
            if (mergedVertices != null) MemoryUtil.memFree(mergedVertices);
            mergedVertices = MemoryUtil.memAlloc(byteSize).order(ByteOrder.nativeOrder());

            for (int i = 0; i < items.size(); i++) {
                copyWholeInstance(items.get(i).instance(), i, vertexOffsets.get(i));
            }
            uploadWholeVertexBuffer(mode, byteSize);
        }

        private void copyWholeInstance(BackendInstance instance, int objectIndex, int globalVertex) {
            FlatModelData data = instance.getData(entryPass);
            int vertexSize = data.getVertexSize();
            int byteCount = data.getVertexCount() * vertexSize;
            MemoryUtil.memCopy(MemoryUtil.memAddress(data.getBuffer()),
                    MemoryUtil.memAddress(mergedVertices) + (long) globalVertex * vertexSize,
                    byteCount);
            patchObjectIndices(globalVertex, data.getVertexCount(), data.getOverlayOffset(), vertexSize, objectIndex);
            contentVersions[objectIndex] = data.getContentVersion();
        }

        private void updateDirtyVertices(List<BatchItem> items) {
            mergedDirty.clear();
            for (int objectIndex = 0; objectIndex < items.size(); objectIndex++) {
                BackendInstance instance = items.get(objectIndex).instance();
                FlatModelData data = instance.getData(entryPass);
                long version = data.getContentVersion();
                if (version == contentVersions[objectIndex]) continue;
                BitSet dirty = data.getDirtyVertices();
                int globalOffset = vertexOffsets.get(objectIndex);
                // Another view or draw path may already have consumed some of these dirty ranges.
                if (dirty.isEmpty() || version != contentVersions[objectIndex] + 1) {
                    copyWholeInstance(instance, objectIndex, globalOffset);
                    mergedDirty.set(globalOffset, globalOffset + data.getVertexCount());
                    continue;
                }
                for (int start = dirty.nextSetBit(0); start >= 0;) {
                    int end = dirty.nextClearBit(start);
                    int byteOffset = start * data.getVertexSize();
                    int byteCount = (end - start) * data.getVertexSize();
                    MemoryUtil.memCopy(MemoryUtil.memAddress(data.getBuffer()) + byteOffset,
                            MemoryUtil.memAddress(mergedVertices)
                                    + (long) (globalOffset + start) * data.getVertexSize(),
                            byteCount);
                    patchObjectIndices(globalOffset + start, end - start, data.getOverlayOffset(),
                            data.getVertexSize(), objectIndex);
                    mergedDirty.set(globalOffset + start, globalOffset + end);
                    start = dirty.nextSetBit(end);
                }
                contentVersions[objectIndex] = version;
            }
            uploadDirtyVertexRanges(mergedDirty);
        }

        private void patchObjectIndices(int firstVertex, int count, int overlayOffset,
                                        int vertexSize, int objectIndex) {
            for (int vertex = firstVertex; vertex < firstVertex + count; vertex++) {
                int offset = vertex * vertexSize + overlayOffset;
                mergedVertices.putShort(offset, (short) objectIndex);
                mergedVertices.putShort(offset + Short.BYTES, (short) 0);
            }
        }

        private void uploadWholeVertexBuffer(VertexFormat.Mode mode, int byteSize) {
            if (vertexBuffer == null) vertexBuffer = new FencedVertexBuffer(RenderState.UML_VERTEX_FORMAT, mode, MAX_MERGE_GAP);
            vertexBuffer.upload(mergedVertices.duplicate().position(0).limit(byteSize), null, true);
        }

        private void uploadDirtyVertexRanges(BitSet dirty) {
            if (dirty.isEmpty() || vertexBuffer == null) return;
            vertexBuffer.upload(mergedVertices.duplicate().clear(), dirty, false);
        }

        private void drawBuffer(BatchKey key, FencedVertexBuffer geometry, int instanceCount,
                                Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
            if (geometry == null || vertexCount == 0) return;
            RenderType renderType = RenderState.getGlobalBatchRenderType(key.pass());
            ShaderInstance shader = null;
            boolean rasterizerDiscard = GL11.glGetBoolean(GL30.GL_RASTERIZER_DISCARD);
            try {
                renderType.setupRenderState();
                shader = RenderSystem.getShader();
                if (!(shader instanceof LatticeGlobalBatchShaderInstance batchShader)) return;
                batchShader.setBatchTextures(instanceTextureId, boneTextureId, instanceCount > 0);
                batchShader.setEmissiveStrength(key.emissiveStrength());
                batchShader.setAmbientLightEnhancement(key.ambientLightEnhancement());
                batchShader.setLighting(key.lighting());
                batchShader.setAlphaMode(key.pass().shaderAlphaMode());
                batchShader.setOitMode(0);
                shader.setDefaultUniforms(key.mode(), modelViewMatrix, projectionMatrix,
                        Minecraft.getInstance().getWindow());
                shader.apply();
                BufferUploader.reset();
                VertexBuffer current = geometry.current();
                current.bind();
                if (rasterizerDiscard) GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
                try (PolygonOffsetScope ignored = PolygonOffsetScope.apply(key.depthBias())) {
                    if (instanceCount > 0) {
                        // FencedVertexBuffer uses Minecraft's sequential index buffer for this mode.
                        GL31.glDrawElementsInstanced(key.mode().asGLMode, key.mode().indexCount(vertexCount),
                                RenderSystem.getSequentialBuffer(key.mode()).type().asGLType, 0L, instanceCount);
                    } else {
                        current.draw();
                    }
                }
                finally {
                    geometry.markSubmitted();
                    instanceBuffers.markSubmitted();
                    boneBuffers.markSubmitted();
                }
            } finally {
                VertexBuffer.unbind();
                BufferUploader.reset();
                renderType.clearRenderState();
                if (rasterizerDiscard) GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
                else GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
                if (shader != null) shader.clear();
            }
        }

        @Override
        public void close() {
            if (vertexBuffer != null) vertexBuffer.close();
            if (mergedVertices != null) MemoryUtil.memFree(mergedVertices);
            instances.close();
            bones.close();
            instanceBuffers.close();
            boneBuffers.close();
            vertexBuffer = null;
            mergedVertices = null;
            instanceTextureId = boneTextureId = 0;
        }
    }
}
