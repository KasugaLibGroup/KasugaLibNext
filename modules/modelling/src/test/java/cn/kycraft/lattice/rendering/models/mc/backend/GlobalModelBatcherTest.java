package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.DummyModelInstance;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;
import java.util.List;
import java.util.concurrent.ForkJoinPool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalModelBatcherTest {
    @Test
    void separatesLightingPoliciesAndDimensionShadesInNativeBatches() {
        var pbr = new GlobalModelBatcher.BatchKey(ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS,
                0, 0, DepthBias.NONE, ModelLighting.PBR);
        var block = new GlobalModelBatcher.BatchKey(ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS,
                0, 0, DepthBias.NONE, ModelLighting.world(ModelLightingMode.BLOCK, null));
        var constantAmbient = new GlobalModelBatcher.BatchKey(ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS,
                0, 0, DepthBias.NONE, new ModelLighting(ModelLightingMode.BLOCK, false, .9f, .9f, .8f, .6f));
        assertNotEquals(pbr, block);
        assertNotEquals(block, constantAmbient);
        assertEquals(block, new GlobalModelBatcher.BatchKey(ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS,
                0, 0, DepthBias.NONE, ModelLighting.world(ModelLightingMode.BLOCK, null)));
    }


    @Test
    void identicalTablesStayResidentButPackingChangesAndFailedWritesRetry() throws Exception {
        int[] uploads = {0};
        float[] last = new float[72];
        try (DummyModelInstance model = new DummyModelInstance();
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), true);
             BatchBonePalette bones = new BatchBonePalette((bytes, dirty, stride) -> 1);
             GlobalModelBatcher.InstanceTable table = new GlobalModelBatcher.InstanceTable((FloatBuffer data) -> {
                 if (++uploads[0] == 4) throw new IllegalStateException("upload failed");
                 data.get(0, last, 0, data.remaining());
                 return uploads[0];
             })) {
            GlobalModelBatcher.SubmissionSnapshots storage = new GlobalModelBatcher.SubmissionSnapshots();
            Matrix4f pose = new Matrix4f().translation(1, 2, 3);
            Matrix3f normal = new Matrix3f().scaling(2, 3, 4);
            GlobalModelBatcher.BatchItem a = storage.capture(backend, pose, normal, 0xfee10002, 0xdead0003, .5f);
            GlobalModelBatcher.BatchItem b = storage.capture(backend, pose, normal, 0, 0, 1f);
            List<GlobalModelBatcher.BatchItem> pair = List.of(a, b);
            bones.update(pair, false);
            assertEquals(1, table.update(pair, bones));
            assertEquals(1, table.update(pair, bones));
            assertEquals(1f, last[12]);
            assertEquals(3f, last[21]);
            assertEquals(4f, last[26]);
            assertEquals(0f, last[27]);
            assertEquals(.5f, last[28]);
            assertEquals(0f, last[30]);
            assertEquals(2f, last[32]);
            assertEquals(0xfee1, last[33]);
            assertEquals(3f, last[34]);
            assertEquals(0xdead, last[35]);
            b.pose().m01(-0f);
            assertEquals(2, table.update(pair, bones));
            assertEquals(-0f, last[37]);
            b.normal().m00(5);
            assertEquals(3, table.update(pair, bones));
            assertEquals(5f, last[52]);
            assertThrows(IllegalStateException.class, () -> table.update(List.of(b, a), bones));
            assertEquals(5, table.update(List.of(b, a), bones));
            assertEquals(5, table.update(List.of(b, a), bones));
            assertEquals(6, table.update(List.of(b), bones));
            assertEquals(7, table.update(List.of(b, a), bones));
            storage.reset();
            storage.capture(backend, pose, normal, 0xfee10002, 0xdead0004, .5f);
            assertEquals(8, table.update(List.of(b, a), bones));
            assertEquals(4f, last[70]);
            storage.close();
        }
    }

    @Test
    void submissionMatricesAndLightingAreCopiedUntilThePassEnds() throws Exception {
        try (DummyModelInstance model = new DummyModelInstance();
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), true)) {
            GlobalModelBatcher.SubmissionSnapshots storage = new GlobalModelBatcher.SubmissionSnapshots();
            Matrix4f pose = new Matrix4f().translation(4, 5, 6);
            Matrix3f normal = new Matrix3f().scaling(2, 3, 4);
            GlobalModelBatcher.BatchItem first = storage.capture(backend, pose, normal, 3, 9, .75f);
            pose.translation(11, 12, 13);
            normal.scaling(5, 6, 7);
            GlobalModelBatcher.BatchItem second = storage.capture(backend, pose, normal, 5, 6, .5f);
            assertNotSame(first, second);
            assertSame(backend, first.instance());
            assertEquals(new Matrix4f().translation(4, 5, 6), first.pose());
            assertEquals(new Matrix3f().scaling(2, 3, 4), first.normal());
            assertEquals(3, first.light());
            assertEquals(9, first.overlay());
            assertEquals(.75f, first.brightness());
            assertEquals(pose, second.pose());
            assertEquals(normal, second.normal());

            storage.reset();
            assertNull(first.instance());
            assertNull(second.instance());
            GlobalModelBatcher.BatchItem nextPass = storage.capture(backend, pose, normal, 13, 17, .125f);
            assertSame(first, nextPass);
            assertEquals(pose, nextPass.pose());
            assertEquals(normal, nextPass.normal());
            assertEquals(13, nextPass.light());
            assertEquals(17, nextPass.overlay());
            assertEquals(.125f, nextPass.brightness());
            storage.close();
            assertNull(nextPass.instance());
        }
    }

    @Test
    void nestedPassDoesNotReuseASnapshotUntilTheOuterFlushCompletes() throws Exception {
        try (DummyModelInstance model = new DummyModelInstance();
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), true)) {
            GlobalModelBatcher.SubmissionSnapshots storage = new GlobalModelBatcher.SubmissionSnapshots();
            Matrix3f normal = new Matrix3f();
            Matrix4f outerPose = new Matrix4f().translation(2, 4, 8);
            GlobalModelBatcher.BatchItem outer = storage.capture(backend, outerPose, normal, 3, 9, .75f);
            storage.beginFlush();
            storage.reset(); // A nested view begins while the outer snapshots are still being read.
            Matrix4f innerPose = new Matrix4f().translation(16, 32, 64);
            GlobalModelBatcher.BatchItem inner = storage.capture(backend, innerPose, normal, 1, 5, .5f);
            storage.beginFlush();
            storage.endFlush();
            assertNotSame(outer, inner);
            assertSame(backend, outer.instance());
            assertEquals(outerPose, outer.pose());
            assertEquals(3, outer.light());
            storage.endFlush();
            assertNull(outer.instance());
            assertSame(outer, storage.capture(backend, innerPose, normal, 1, 5, .5f));
            storage.close();
        }
    }

    @Test
    void submissionsPastTheRetentionCapAreNotPooled() throws Exception {
        try (DummyModelInstance model = new DummyModelInstance();
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), true)) {
            GlobalModelBatcher.SubmissionSnapshots storage = new GlobalModelBatcher.SubmissionSnapshots();
            Matrix4f pose = new Matrix4f();
            Matrix3f normal = new Matrix3f();
            GlobalModelBatcher.BatchItem overflow = null;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < GlobalModelBatcher.SubmissionSnapshots.MAX_RETAINED; i++) {
                    storage.capture(backend, pose, normal, 0, 0, 1f);
                }
                GlobalModelBatcher.BatchItem extra = storage.capture(backend, pose, normal, 0, 0, 1f);
                assertNotSame(overflow, extra);
                assertSame(backend, extra.instance());
                overflow = extra;
                storage.reset();
            }
            storage.close();
        }
    }

    @Test
    void limitsAChunkByInstanceTextureCapacity() {
        assertEquals(3, GlobalModelBatcher.nextChunkEnd(5, 0, 27, ignored -> 0));
        assertEquals(5, GlobalModelBatcher.nextChunkEnd(5, 3, 27, ignored -> 0));
    }

    @Test
    void limitsAChunkByCombinedBoneTextureCapacity() {
        assertEquals(2, GlobalModelBatcher.nextChunkEnd(4, 0, 100, ignored -> 40));
    }

    @Test
    void preservesTheSignedShortObjectIndexLimit() {
        assertEquals(Short.MAX_VALUE, GlobalModelBatcher.nextChunkEnd(
                40_000, 0, Integer.MAX_VALUE, ignored -> 0));
    }

    @Test
    void rejectsAnItemThatCannotFitInTheAvailableTextureBuffer() {
        assertThrows(IllegalStateException.class,
                () -> GlobalModelBatcher.nextChunkEnd(1, 0, 8, ignored -> 0));
        assertThrows(IllegalStateException.class,
                () -> GlobalModelBatcher.nextChunkEnd(1, 0, 100, ignored -> 101));
    }

    @Test
    void instancesIdenticalBatchesAndKeepsSmallRunsInMixedBatchesMerged() {
        assertFalse(GlobalModelBatcher.shouldInstance(1, 1, 32_768));
        assertTrue(GlobalModelBatcher.shouldInstance(2, 2, 512));
        assertFalse(GlobalModelBatcher.shouldInstance(2, 4, 512));
        assertTrue(GlobalModelBatcher.shouldInstance(2, 4, 32_768));
    }

    @Test
    void keepsOpaqueAndMaskSectionsInDifferentBatches() {
        GlobalModelBatcher.BatchKey opaque = new GlobalModelBatcher.BatchKey(
                ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS, 0, 0, DepthBias.NONE);
        GlobalModelBatcher.BatchKey mask = new GlobalModelBatcher.BatchKey(
                ModelRenderPass.MASK, VertexFormat.Mode.QUADS, 0, 0, DepthBias.NONE);

        assertNotEquals(opaque, mask);
    }

    @Test
    void separatesDepthPoliciesWithoutSplittingEquivalentPolicies() {
        var plain = new GlobalModelBatcher.BatchKey(
                ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS, 0, 0, DepthBias.NONE);
        var overlay = new GlobalModelBatcher.BatchKey(
                ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS, 0, 0, DepthBias.DECAL);
        var equivalent = new GlobalModelBatcher.BatchKey(
                ModelRenderPass.OPAQUE, VertexFormat.Mode.QUADS, 0, 0, new DepthBias(-1, -1));
        assertNotEquals(plain, overlay, "a decal must not inherit a neighbouring object's depth policy");
        assertEquals(overlay, equivalent);
    }
}
