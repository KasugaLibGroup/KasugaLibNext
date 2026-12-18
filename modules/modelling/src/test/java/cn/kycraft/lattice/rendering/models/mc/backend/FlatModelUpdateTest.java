package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.data_type.MCRenderableContext;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import java.util.concurrent.ForkJoinPool;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.CpuVertexSkinning;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.*;
import cn.kycraft.lattice.rendering.models.uml.structure.material.*;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.*;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.joml.*;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FlatModelUpdateTest {
    @Test void independentConsumersCatchUpAcrossSkippedFramesAndDeactivation() throws Exception {
        Fixture f = fixture();
        try (var first = data(f.model, false); var second = data(f.model, false)) {
            first.getDirtyVertices().clear(); second.getDirtyVertices().clear();
            f.model.getMorph().activateMorph("pos", 1f);
            f.model.getMorph().activateMorph("uv", 1f);
            assertTrue(first.updateModel());
            assertEquals(2f, first.getBuffer().getFloat(first.getPosOffset()));
            assertEquals(.75f, first.getBuffer().getFloat(first.getTextureUvOffset()));
            f.model.getMorph().activateMorph("pos", .5f);
            first.getDirtyVertices().clear(); first.updateModel();
            assertTrue(second.updateModel());
            assertEquals(1f, second.getBuffer().getFloat(second.getPosOffset()));
            assertEquals(.75f, second.getBuffer().getFloat(second.getTextureUvOffset()));
            first.getDirtyVertices().clear(); second.getDirtyVertices().clear();
            f.model.getMorph().deactivateMorph("pos"); first.updateModel(); second.updateModel();
            assertEquals(0f, second.getBuffer().getFloat(second.getPosOffset()));
            assertEquals(.75f, second.getBuffer().getFloat(second.getTextureUvOffset()));
            first.getDirtyVertices().clear(); assertFalse(first.updateModel());
        }
    }

    @Test void materialMorphWritesColorInEveryConsumerAndBrightnessDoesNotBakeIntoVertexColor() throws Exception {
        Fixture f = fixture();
        try (var first = data(f.model, false); var second = data(f.model, false)) {
            first.getDirtyVertices().clear(); second.getDirtyVertices().clear();
            long skinningVersion = second.getSkinningSourceVersion();
            f.model.getMorph().activateMorph("color", 1f);
            first.updateModel(); second.updateModel();
            assertEquals(128, Byte.toUnsignedInt(first.getBuffer().get(first.getColorOffset() + 3)));
            assertEquals(128, Byte.toUnsignedInt(second.getBuffer().get(second.getColorOffset() + 3)));
            second.getDirtyVertices().clear(); second.setBrightness(.25f); second.updateModel();
            assertEquals(128, Byte.toUnsignedInt(second.getBuffer().get(second.getColorOffset() + 3)));
            assertEquals(255, Byte.toUnsignedInt(second.getBuffer().get(second.getColorOffset())));
            assertTrue(second.getDirtyVertices().isEmpty());
            assertEquals(skinningVersion, second.getSkinningSourceVersion());
        }
    }

    @Test void zeroBrightnessLeavesAuthoredVertexColorIntact() throws Exception {
        Fixture f = fixture();
        try (var data = data(f.model, false)) {
            data.getDirtyVertices().clear();
            data.setBrightness(0f);
            data.updateModel();
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(data.getColorOffset())));
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(data.getColorOffset() + 1)));
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(data.getColorOffset() + 2)));
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(data.getColorOffset() + 3)));
        }
    }

    @Test void packedLightingKeepsColorsAndDefersWritesWhileInstanced() throws Exception {
        try (ModelInstance model = fixture().model; FlatModelData data = data(model, false)) {
            data.updateModel();
            data.getDirtyVertices().clear();
            long version = data.getContentVersion();
            int color = data.getBuffer().getInt(data.getColorOffset());
            data.setLight(0x00400020);
            data.setOverlay(0x0003000a);
            assertFalse(data.updateModel(false, false));
            assertTrue(data.getDirtyVertices().isEmpty());
            assertEquals(version, data.getContentVersion());
            assertTrue(data.updateModel(false, true));
            assertEquals(version + 1, data.getContentVersion());
            assertEquals(data.getVertexCount(), data.getDirtyVertices().cardinality());
            for (int i = 0; i < data.getVertexCount(); i++) {
                int base = i * data.getVertexSize();
                assertEquals(color, data.getBuffer().getInt(base + data.getColorOffset()));
                assertEquals(0x20, data.getBuffer().getShort(base + data.getLightmapOffset()));
                assertEquals(0x40, data.getBuffer().getShort(base + data.getLightmapOffset() + 2));
                assertEquals(10, data.getBuffer().getShort(base + data.getOverlayOffset()));
                assertEquals(3, data.getBuffer().getShort(base + data.getOverlayOffset() + 2));
            }
            data.getDirtyVertices().clear();
            assertFalse(data.updateModel(false, true));
            assertTrue(data.getDirtyVertices().isEmpty());
        }
    }

    @Test void uniformDrawsReuseGeometryUntilAPackedConsumerNeedsTheLatestValues() throws Exception {
        try (ModelInstance model = fixture().model; FlatModelData data = data(model, false)) {
            data.updateModel();
            data.getDirtyVertices().clear();
            long version = data.getContentVersion();
            Object geometry = data.getBatchGeometry();
            int originalLight = data.getBuffer().getInt(data.getLightmapOffset());
            int originalOverlay = data.getBuffer().getInt(data.getOverlayOffset());
            for (int i = 1; i <= 11; i++) {
                data.setLight(0x00400000 | (i << 4));
                data.setOverlay(0x00030000 | i);
                assertFalse(data.updateForDraw(true));
                assertFalse(data.updateModel(false, false));
                assertTrue(data.getDirtyVertices().isEmpty());
                assertEquals(version, data.getContentVersion());
                assertSame(geometry, data.getBatchGeometry());
                assertEquals(originalLight, data.getBuffer().getInt(data.getLightmapOffset()));
                assertEquals(originalOverlay, data.getBuffer().getInt(data.getOverlayOffset()));
            }
            assertEquals(0x004000b0, data.getLightmap());
            assertEquals(0x0003000b, data.getOverlay());
            assertTrue(data.updateForDraw(false));
            assertEquals(version + 1, data.getContentVersion());
            assertEquals(data.getVertexCount(), data.getDirtyVertices().cardinality());
            for (int i = 0; i < data.getVertexCount(); i++) {
                int base = i * data.getVertexSize();
                assertEquals(176, data.getBuffer().getShort(base + data.getLightmapOffset()));
                assertEquals(64, data.getBuffer().getShort(base + data.getLightmapOffset() + 2));
                assertEquals(11, data.getBuffer().getShort(base + data.getOverlayOffset()));
                assertEquals(3, data.getBuffer().getShort(base + data.getOverlayOffset() + 2));
            }
            data.getDirtyVertices().clear();
            assertFalse(data.updateForDraw(false));
            assertTrue(data.getDirtyVertices().isEmpty());
        }
    }

    @Test void uniformLightingStillPublishesColorAlphaAndGeometryChanges() throws Exception {
        try (ModelInstance model = fixture().model; FlatModelData data = data(model, false)) {
            data.updateModel();
            data.getDirtyVertices().clear();
            int color = data.getColorOffset();
            data.setVertexColor(0, new Vector4f(.5f, 1, 1, .25f));
            data.setLight(0x00f00040);
            assertTrue(data.updateForDraw(true));
            assertEquals(128, Byte.toUnsignedInt(data.getBuffer().get(color)));
            assertEquals(64, Byte.toUnsignedInt(data.getBuffer().get(color + 3)));
            data.getDirtyVertices().clear();
            data.setReadAlpha(false);
            data.setLight(0x00f00060);
            assertTrue(data.updateForDraw(true));
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(color + 3)));
            assertEquals(data.getVertexCount(), data.getDirtyVertices().cardinality());
            data.getDirtyVertices().clear();
            model.getMorph().activateMorph("pos", 1f);
            model.update();
            data.setOverlay(0x00030002);
            assertTrue(data.updateForDraw(true));
            assertEquals(2f, data.getBuffer().getFloat(data.getPosOffset()));
            assertTrue(data.getDirtyVertices().get(0));
            data.getDirtyVertices().clear();
            data.updateForDraw(false);
            assertEquals(96, data.getBuffer().getShort(data.getLightmapOffset()));
            assertEquals(2, data.getBuffer().getShort(data.getOverlayOffset()));
        }
    }

    @Test void materialMorphAndAlphaTogglesDoNotMakeLaterLightChangesRewriteGeometry() throws Exception {
        try (ModelInstance model = fixture().model; FlatModelData data = data(model, false)) {
            data.updateModel();
            data.getDirtyVertices().clear();
            model.getMorph().activateMorph("color", 1f);
            model.update();
            data.setLight(0x00400030);
            assertTrue(data.updateForDraw(true));
            int alpha = data.getColorOffset() + 3;
            assertEquals(128, Byte.toUnsignedInt(data.getBuffer().get(alpha)));
            data.getDirtyVertices().clear();
            data.setLight(0x00800040);
            assertFalse(data.updateForDraw(true));
            assertTrue(data.getDirtyVertices().isEmpty());

            data.setReadAlpha(false);
            assertTrue(data.updateForDraw(true));
            for (int i = 0; i < data.getVertexCount(); i++) {
                assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(i * data.getVertexSize() + alpha)));
            }
            data.setReadAlpha(true);
            assertTrue(data.updateForDraw(true));
            for (int i = 0; i < data.getVertexCount(); i++) {
                assertEquals(128, Byte.toUnsignedInt(data.getBuffer().get(i * data.getVertexSize() + alpha)));
            }
            data.getDirtyVertices().clear();
            data.setOverlay(0x00030004);
            assertFalse(data.updateForDraw(true));
            assertTrue(data.getDirtyVertices().isEmpty());
            assertTrue(data.updateForDraw(false));
            assertEquals(64, data.getBuffer().getShort(data.getLightmapOffset()));
            assertEquals(4, data.getBuffer().getShort(data.getOverlayOffset()));
        }
    }

    @Test void lightingRefreshPicksUpColorSettersAndAlphaWithoutConsumingDeferredLight() throws Exception {
        try (ModelInstance model = fixture().model; FlatModelData data = data(model, false)) {
            data.updateModel();
            int start = data.getColorOffset();
            data.setVertexColor(0, new Vector4f(.5f, 1, 1, .25f));
            data.setLight(1);
            data.updateBOL();
            assertEquals(128, Byte.toUnsignedInt(data.getBuffer().get(start)));
            assertEquals(64, Byte.toUnsignedInt(data.getBuffer().get(start + 3)));
            data.setMeshColors(0, new Vector4f(1, .25f, 1, 1));
            data.setOverlay(2);
            data.updateBOL();
            assertEquals(64, Byte.toUnsignedInt(data.getBuffer().get(start + 1)));
            data.setMaterialColor(0, new Vector4f(1, 1, .5f, 1));
            data.setLight(3);
            data.updateBOL();
            assertEquals(128, Byte.toUnsignedInt(data.getBuffer().get(start + 2)));
            data.setReadAlpha(false);
            data.setLight(4);
            assertTrue(data.updateModel(false, false));
            assertEquals(255, Byte.toUnsignedInt(data.getBuffer().get(start + 3)));
            assertEquals(3, data.getBuffer().getShort(data.getLightmapOffset()));
            assertTrue(data.updateModel(false, true));
            assertEquals(4, data.getBuffer().getShort(data.getLightmapOffset()));
            data.setReadAlpha(true);
            data.updateBOL();
            assertEquals(64, Byte.toUnsignedInt(data.getBuffer().get(start + 3)));
        }
    }

    @Test void batchGeometryIgnoresPackedLightingAndTracksVertexAndMaterialChanges() throws Exception {
        ModelInstance first = fixture().model;
        Model asset = first.getModel();
        try (first;
             ModelInstance second = new ModelInstance(asset, null, null, null, null, null);
             FlatModelData reference = data(first, false);
             FlatModelData instance = data(second, false)) {
            reference.updateModel();
            instance.updateModel();
            reference.getDirtyVertices().clear();
            instance.getDirtyVertices().clear();
            assertTrue(instance.shareBatchGeometry(reference));
            Object geometry = reference.getBatchGeometry();
            instance.setLight(0x00f000f0);
            instance.setOverlay(0x0003000a);
            assertFalse(instance.updateModel(false, false));
            assertSame(geometry, instance.getBatchGeometry());
            assertTrue(instance.updateModel());
            assertNotEquals(reference.getBuffer().getInt(reference.getOverlayOffset()),
                    instance.getBuffer().getInt(instance.getOverlayOffset()));
            assertTrue(instance.shareBatchGeometry(reference));
            instance.getDirtyVertices().clear();

            for (String name : List.of("pos", "uv", "color")) {
                second.getMorph().activateMorph(name, 1f);
                assertTrue(instance.updateModel(true, false));
                assertFalse(instance.shareBatchGeometry(reference));
                instance.getDirtyVertices().clear();
                second.getMorph().deactivateMorph(name);
                assertTrue(instance.updateModel(true, false));
                assertTrue(instance.shareBatchGeometry(reference));
                instance.getDirtyVertices().clear();
            }
        }
    }

    @Test void cpuMorphUpdatesWithoutSkeletonVersionChange() throws Exception {
        Fixture f = fixture();
        try (var data = data(f.model, true)) {
            data.getDirtyVertices().clear();
            f.model.getMorph().activateMorph("pos", 1f); data.updateModel();
            assertEquals(2f, data.getBuffer().getFloat(data.getPosOffset()));
        }
    }

    @Test void cpuSkinningConsumesChangedBoneMatricesAndMorphedPositions() throws Exception {
        Fixture f = fixture();
        Bone root = f.model.getModel().getBones()[0];
        for (Vertex vertex : f.model.getModel().getVertices()) {
            vertex.setBinding(new BoneBinding(new cn.kycraft.lattice.structure.Pair[]{cn.kycraft.lattice.structure.Pair.of(root,1f)},
                    BoneBindingFunc.BDEF,null));
        }
        try (var data = data(f.model,true)) {
            data.getDirtyVertices().clear();
            f.model.getSkeletonInstance().transformRoot(new Transform().translate(1,2,3));
            data.updateModel();
            assertEquals(1f,data.getBuffer().getFloat(data.getPosOffset()));
            assertEquals(2f,data.getBuffer().getFloat(data.getPosOffset()+4));
            assertEquals(3f,data.getBuffer().getFloat(data.getPosOffset()+8));
            data.getDirtyVertices().clear(); f.model.getMorph().activateMorph("pos",1f); data.updateModel();
            assertEquals(3f,data.getBuffer().getFloat(data.getPosOffset()));
        }
    }

    @Test void cpuReadersTrackSubtreesAndCatchUpAfterSkippedPoses() throws Exception {
        try (ModelInstance model = branchedModel(); FlatModelData first = data(model, true);
             FlatModelData delayed = data(model, true)) {
            first.updateModel();
            delayed.updateModel();
            first.getDirtyVertices().clear();
            delayed.getDirtyVertices().clear();
            Bone[] bones = model.getModel().getBones();
            BitSet subtree = new BitSet();
            first.markBoneDirty(bones[1], subtree);
            assertEquals(BitSet.valueOf(new long[]{0b011}), subtree);

            model.getSkeletonInstance().transform(bones[2], new Transform().translate(2, 0, 0));
            first.updateModel();
            assertEquals(BitSet.valueOf(new long[]{0b001}), first.getDirtyVertices());
            assertEquals(2f, first.getBuffer().getFloat(first.getPosOffset()));
            first.getDirtyVertices().clear();

            model.getSkeletonInstance().transform(bones[1], new Transform().translate(3, 0, 0));
            first.updateModel();
            assertEquals(subtree, first.getDirtyVertices());
            assertEquals(5f, first.getBuffer().getFloat(first.getPosOffset()));
            // No upload yet. Re-reading this frame must not skin vertices again.
            long version = first.getContentVersion();
            assertFalse(first.updateModel());
            assertEquals(version, first.getContentVersion());
            assertEquals(subtree, first.getDirtyVertices());

            model.getSkeletonInstance().transform(bones[3], new Transform().translate(4, 0, 0));
            first.updateForVersion();
            assertEquals(4f, first.getBuffer().getFloat(2 * first.getVertexSize() + first.getPosOffset()));
            assertEquals(3, first.getDirtyVertices().cardinality());
            delayed.updateModel();
            assertEquals(3, delayed.getDirtyVertices().cardinality());
            assertEquals(-1, first.getBuffer().mismatch(delayed.getBuffer()));
            delayed.getDirtyVertices().clear();
            assertFalse(delayed.updateModel());
        }
    }

    @Test void stagedGpuPaletteMatchesAFullRebuildAcrossSparseAndSkippedPoses() throws Exception {
        try (ModelInstance model = branchedModel();
             BoneTransformTBO current = new BoneTransformTBO(model.getSkeletonInstance());
             BoneTransformTBO delayed = new BoneTransformTBO(model.getSkeletonInstance())) {
            for (String bone : List.of("left", "right", "leaf", "root")) {
                model.getSkeletonInstance().transform(bone, new Transform().translate(1, 2, 3).rotate(.2f, .4f, 0, false));
                model.update();
                current.updateForVersion();
                try (BoneTransformTBO rebuilt = new BoneTransformTBO(model.getSkeletonInstance())) {
                    assertEquals(0, current.getUploadCache().position());
                    assertEquals(-1, rebuilt.getUploadCache().mismatch(current.getUploadCache()));
                    if (bone.equals("leaf")) {
                        delayed.updateForVersion();
                        assertEquals(-1, rebuilt.getUploadCache().mismatch(delayed.getUploadCache()));
                    }
                }
            }
        }
    }

    @Test void morphAndBoneChangesUseTheSamePoseAndWriteOnce() throws Exception {
        try (ModelInstance model = branchedModel(); FlatModelData data = data(model, true)) {
            data.updateModel();
            data.getDirtyVertices().clear();
            long version = data.getContentVersion();
            model.getMorph().activateMorph("pos", 1f);
            model.getSkeletonInstance().transformRoot(new Transform().translate(3, 0, 0));
            assertTrue(data.updateModel());
            assertEquals(5f, data.getBuffer().getFloat(data.getPosOffset()));
            assertEquals(version + 1, data.getContentVersion());
            data.getDirtyVertices().clear();
            model.getSkeletonInstance().transform("right", new Transform().translate(2, 0, 0));
            data.updateModel();
            assertEquals(BitSet.valueOf(new long[]{0b100}), data.getDirtyVertices());
        }
    }

    @Test void bothCpuBdefPathsUseTheForwardCompositeForTangents() throws Exception {
        try (ModelInstance model = branchedModel()) {
            Vertex vertex = model.getModel().getVertices()[0];
            Mesh mesh = model.getModel().getMeshes()[0];
            Vector3f normal = new Vector3f(1, 1, 0).normalize();
            vertex.getNormals().put(mesh, normal);
            Skeleton skeleton = model.getModel().getSkeleton();
            Bone leaf = skeleton.getBoneMap().get("leaf");
            skeleton.getBindingInverse(leaf).scale(2, 1, 1);
            model.getSkeletonInstance().transform(leaf, new Transform().translate(7, 8, 9).scale(2, 1, 2));
            model.getSkeletonInstance().updateTransform();
            Vector3f expected = new Vector3f(4, -1, 2).normalize();
            try (FlatModelData data = data(model, true)) {
                data.setVertexNormal(0, normal);
                data.setVertexTangent(0, new Vector4f(1, -1, 1, -1));
                Vector4f tangent = new Vector4f();
                Vector3f skinnedNormal = new Vector3f();
                data.applyBdef(0, new Vector3f(), skinnedNormal, tangent, new Vector3f(), new Vector3f(), new Vector3f());
                assertEquals(0, new Vector3f(tangent.x, tangent.y, tangent.z).distance(expected), 1e-5);
                assertEquals(0, skinnedNormal.dot(expected), 1e-5);
                assertEquals(-1, tangent.w);
            }

            ByteBuffer packed = ByteBuffer.allocate(32);
            packed.putFloat(16, 1).putFloat(20, -1).putFloat(24, 1).putFloat(28, -1);
            CpuVertexSkinning skinning = new CpuVertexSkinning(packed, 32, Map.of(
                    VertexFormatElement.POSITION, 0, VertexFormatElement.NORMAL, 12, RenderState.TANGENT, 16),
                    skeleton, List.of(vertex), List.of(mesh), false);
            skinning.captureBaseTangents();
            skinning.updateRange(model.getSkeletonInstance(), 0, 1, CpuVertexSkinning.Tangents.SKIN, null);
            assertEquals(0, new Vector3f(packed.getFloat(16), packed.getFloat(20), packed.getFloat(24)).distance(expected), 1e-5);
            assertEquals(-1, packed.getFloat(28));
            assertEquals(1f / 4, (float) packed.get(12) / packed.get(13), .01f);
        }
    }

    private static ModelInstance branchedModel() {
        Bone root = new Bone("root", new Transform(), null);
        Bone left = new Bone("left", new Transform(), null);
        Bone leaf = new Bone("leaf", new Transform(), null);
        Bone right = new Bone("right", new Transform(), null);
        root.setChildren(new Bone[]{left, right});
        left.setChildren(new Bone[]{leaf});
        leaf.setChildren(new Bone[0]);
        right.setChildren(new Bone[0]);
        left.setParent(root);
        right.setParent(root);
        leaf.setParent(left);
        Bone[] bones = {root, left, leaf, right};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        try (ModelInstance template = fixture().model) {
            Model source = template.getModel();
            Vertex[] vertices = source.getVertices();
            Bone[] bindings = {leaf, left, right};
            for (int i = 0; i < vertices.length; i++) {
                vertices[i].setBinding(new BoneBinding(new cn.kycraft.lattice.structure.Pair[]{
                        cn.kycraft.lattice.structure.Pair.of(bindings[i], 1f)}, BoneBindingFunc.BDEF, null));
            }
            Model model = new Model(vertices, source.getMeshes(), bones, skeleton, source.getMaterialSet(),
                    MeshMode.TRIANGLES, null, null);
            model.getMorph().addMorph("pos", new VertexPosMorph<>(vertices[0], "pos", new Vector3f(2, 0, 0)));
            return new ModelInstance(model, null, null, null, null, null);
        }
    }

    @Test void skipRequiresExactlyOneStablePartAndAnAlreadyPreparedFrame() throws Exception {
        try (ModelInstance model = branchedModel();
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), false, true)) {
            Object frame = new Object();
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, frame));
            model.prepareRenderFrame(frame);
            assertTrue(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, frame));
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.OPAQUE, frame));
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, new Object()));

            model.forceUpdate();
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, frame));
            model.prepareRenderFrame(frame);
            assertTrue(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, frame));

            model.getSkeletonInstance().setBoneVisible("root", false);
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.MASK, frame));
            assertFalse(backend.hasPass(ModelRenderPass.OPAQUE));
        }
        try (ModelInstance model = fixture(true).model;
             BackendInstance backend = new BackendInstance(model, ForkJoinPool.commonPool(), false, true)) {
            Object frame = new Object();
            model.prepareRenderFrame(frame);
            assertFalse(backend.skipPreparedEmptyPass(ModelRenderPass.TRANSLUCENT, frame),
                    "mixed-pass models stay on the reference draw path");
        }
    }

    @Test void stockEmptyPassAvoidsPoseAndLightAfterRootPrepare() throws Exception {
        try (ModelInstance model = fixture().model; MCBackend backend = new MCBackend()) {
            int[] samples = {0};
            model.setRootTransformDriver(tick -> samples[0]++);
            backend.add("part", new MCBridge(), model);
            MCBackendContext emptyView = new MCBackendContext(null, new PoseStack(), null, null, null, null,
                    new Matrix4f(), new Matrix4f(), 0, DeltaTracker.ONE, null) {
                @Override public PoseStack getPoseStack() { throw new AssertionError("empty draw"); }
            };
            assertTrue(backend.prepareTranslucent(emptyView).isEmpty());
            assertTrue(backend.prepareTranslucent(emptyView).isEmpty());
            assertEquals(1, samples[0]);

            IllegalStateException ready = new IllegalStateException("ready to draw");
            MCBackendContext itemView = new MCBackendContext(null, new PoseStack(), null, null, null, null,
                    new Matrix4f(), new Matrix4f(), 0, DeltaTracker.ONE, null) {
                @Override public ItemLighting getItemLighting() { return new ItemLighting(0x00400020, 0x0003000a); }
                @Override public Matrix4f getModelViewMatrix() { throw ready; }
            };
            MCRenderableContext renderable = (MCRenderableContext) backend.getRenderingObjects().get("part");
            assertSame(ready, assertThrows(IllegalStateException.class, () -> backend.render(renderable, itemView)));
            FlatModelData opaque = renderable.apply().getData(ModelRenderPass.OPAQUE);
            assertEquals(0x00400020, opaque.getLightmap());
            assertEquals(0x0003000a, opaque.getOverlay());
            opaque.updateForDraw(false);
            assertEquals(0x20, opaque.getBuffer().getShort(opaque.getLightmapOffset()));
            assertTrue(itemView.getPoseStack().clear());
            assertEquals(1, samples[0]);
        }
    }

    @Test void skipProbeDoesNotInvokeAnUnallocatedRenderableFactory() throws Exception {
        try (ModelInstance model = fixture().model; MCBackend backend = new MCBackend()) {
            model.setRootTransformDriver(tick -> {});
            MCBridge bridge = new MCBridge();
            backend.add("first", bridge, model);
            MCBackendContext setup = new MCBackendContext(null, new PoseStack(), null, null, null, null,
                    new Matrix4f(), new Matrix4f(), 0, DeltaTracker.ONE, null).withItemLighting(3, 5);
            assertTrue(backend.prepareTranslucent(setup).isEmpty());

            try (MCRenderableContext other = new MCRenderableContext(bridge, model,
                    ignored -> { throw new AssertionError("factory must not run early"); })) {
                IllegalStateException beforeDraw = new IllegalStateException("before draw");
                MCBackendContext view = new MCBackendContext(null, new PoseStack(), null, null, null, null,
                        new Matrix4f(), new Matrix4f(), 0, DeltaTracker.ONE, null) {
                    @Override public PoseStack getPoseStack() { throw beforeDraw; }
                };
                assertSame(beforeDraw, assertThrows(IllegalStateException.class, () -> backend.render(other, view)));
                assertNull(other.peekRenderable());
            }
        }
    }

    @Test void emptyPassDoesNotSwallowCustomCallbacksOrSyntheticLightPhase() throws Exception {
        int[] callbacks = {0};
        try (ModelInstance model = fixture().model; MCBackend backend = new MCBackend() {
            @Override protected MCRenderableContext createContext(MCBridge bridge, ModelInstance instance) {
                return new MCRenderableContext(bridge, instance, m -> bridge.createRenderable(m, executor)) {
                    @Override public BackendTransform beforeRender(MCBackendContext context) {
                        callbacks[0]++;
                        return null;
                    }
                };
            }
        }) {
            model.setRootTransformDriver(tick -> {});
            backend.add("part", new MCBridge(), model);
            MCBackendContext view = new MCBackendContext(null, new PoseStack(), null, null, null, null,
                    new Matrix4f(), new Matrix4f(), 0, DeltaTracker.ONE, null);
            FlatModelData opaque = backend.getRenderingObjects().get("part").apply().getData(ModelRenderPass.OPAQUE);
            assertTrue(backend.prepareTranslucent(view).isEmpty());
            assertEquals(0f, opaque.getBrightness());
            assertTrue(backend.prepareTranslucent(view).isEmpty());
            assertEquals((float) java.lang.Math.sin(.05f), opaque.getBrightness());
            assertEquals(2, callbacks[0]);
        }
    }

    @Test void layeredMaterialOffsetsUseAllThreeComponents() throws Exception {
        Fixture f = fixture(true);
        try (var data = data(f.model,false)) {
            int secondMaterial = 3 * data.getVertexSize() + data.getPosOffset();
            assertEquals(0f,data.getBuffer().getFloat(secondMaterial));
            assertEquals(0f,data.getBuffer().getFloat(secondMaterial+4));
            assertEquals(.0001f,data.getBuffer().getFloat(secondMaterial+8),1e-7);
        }
    }

    @Test void distinctAlphaPassesBothReceiveSharedVertexChanges() throws Exception {
        Fixture f = fixture(true);
        try (var opaque = data(f.model,false,ModelRenderPass.OPAQUE);
             var mask = data(f.model,false,ModelRenderPass.MASK)) {
            assertEquals(3,opaque.getVertexCount()); assertEquals(3,mask.getVertexCount());
            opaque.getDirtyVertices().clear(); mask.getDirtyVertices().clear();
            f.model.getMorph().activateMorph("pos",1f); f.model.getMorph().activateMorph("uv",1f);
            opaque.updateModel(); mask.updateModel();
            assertEquals(2f,opaque.getBuffer().getFloat(opaque.getPosOffset()));
            assertEquals(2f,mask.getBuffer().getFloat(mask.getPosOffset()));
            assertEquals(.75f,opaque.getBuffer().getFloat(opaque.getTextureUvOffset()));
            assertEquals(0f,mask.getBuffer().getFloat(mask.getTextureUvOffset()));
            opaque.getDirtyVertices().clear(); mask.getDirtyVertices().clear();
            f.model.getMorph().activateMorph("color",1f); mask.updateModel(); opaque.updateModel();
            assertEquals(128,Byte.toUnsignedInt(opaque.getBuffer().get(opaque.getColorOffset()+3)));
            assertEquals(255,Byte.toUnsignedInt(mask.getBuffer().get(mask.getColorOffset()+3)));
        }
    }

    private static FlatModelData data(ModelInstance instance, boolean cpu) {
        return data(instance,cpu,null);
    }
    private static FlatModelData data(ModelInstance instance, boolean cpu, ModelRenderPass pass) {
        return new FlatModelData(instance, RenderState.UML_VERTEX_FORMAT.getVertexSize(),
                FlatModelData.genVertexFormat(RenderState.UML_VERTEX_FORMAT), null, 1, true, cpu, 0, 0, pass);
    }

    private static Fixture fixture() { return fixture(false); }
    private static Fixture fixture(boolean mixed) {
        Bone root = new Bone("root", new Transform(), null); root.setChildren(new Bone[0]);
        Skeleton skeleton = new Skeleton(new Bone[]{root}, root, new Anchor[0], null, new Transform());
        Material material = new Material(new Texture[0], null);
        Sprite sprite = new Sprite(null, new Vector2f(0,0), new Vector2f(1,0), new Vector2f(1,1),
                new Vector2f(0,1), null, null, null, null);
        material.addSprite(new SpriteSet(null, sprite));
        Material mask = new Material(new Texture[0],new cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData() {
            @Override public cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode alphaMode() {
                return cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode.MASK;
            }
        });
        mask.addSprite(new SpriteSet(null,sprite));
        Vertex[] vertices = {new Vertex(new Vector3f(), null), new Vertex(new Vector3f(1,0,0), null),
                new Vertex(new Vector3f(0,1,0), null)};
        for (Vertex v : vertices) v.setBinding(new BoneBinding(new cn.kycraft.lattice.structure.Pair[0], BoneBindingFunc.IDENTITY, null));
        Mesh mesh = new Mesh(vertices, new Vector3f(0,0,1), new Transform(), mixed ? new Material[]{material,mask} : new Material[]{material}, null);
        for (Vertex v : vertices) { v.getNormals().put(mesh,new Vector3f(0,0,1)); v.addUV(mesh,material,new Vector2f()); v.addUV(mesh,mask,new Vector2f()); }
        MaterialSet materials = new MaterialSet(List.of(),mixed ? List.of(material,mask) : List.of(material));
        Model model = new Model(vertices,new Mesh[]{mesh},new Bone[]{root},skeleton,materials,MeshMode.TRIANGLES,null,null);
        model.getMorph().addMorph("pos", new VertexPosMorph<>(vertices[0],"pos",new Vector3f(2,0,0)));
        model.getMorph().addMorph("uv", new VertexUvMorph<>(vertices[0],"uv",mesh,material,new Vector2f(.75f,.5f)));
        model.getMorph().addMorph("color",new MaterialColorMorph<>(material,"color",new Vector4f(1,1,1,.5f)));
        return new Fixture(new ModelInstance(model,null,null,null,new MaterialSetInstance(materials),null));
    }
    private record Fixture(ModelInstance model) {}
}
