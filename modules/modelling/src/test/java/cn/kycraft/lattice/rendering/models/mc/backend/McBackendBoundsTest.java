package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.uml.backend.BackendContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RootTransformDriver;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.MCRenderableContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPoseBinding;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.AnimationLod;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class McBackendBoundsTest {

    @Test void drawMetadataTracksInPlaceChangesAndKeepsPublicResultsIndependent() throws Exception {
        try (ModelInstance model = fixture(); MCRenderableContext mount = new MCRenderableContext(new MCBridge(), model)) {
            MCBackend.RootMetadata metadata = new MCBackend.RootMetadata();
            Transform root = model.getSkeletonInstance().getTransform();
            root.translate(2, 3, 4);
            long version = model.getSkeletonInstance().getVersion();
            MCBackend.BackendTransform first = metadata.resolve(model);
            assertSame(first, metadata.resolve(model));
            MCBackend.BackendTransform exposed = mount.beforeRender(null);
            exposed.getPosition().zero();
            exposed.getPreciseWorldPosition().zero();
            assertEquals(new Vector3f(2, 3, 4), metadata.resolve(model).getPosition());
            assertEquals(new Vector3d(2, 3, 4), first.getPreciseWorldPosition());

            root.translate(1, 0, 0).rotate(25, 0, 0, true).scale(1, 2, 3);
            assertEquals(version, model.getSkeletonInstance().getVersion());
            MCBackend.BackendTransform moved = metadata.resolve(model);
            assertNotSame(first, moved);
            assertEquals(new Vector3f(3, 3, 4), moved.getPosition());
            assertEquals(mount.beforeRender(null).getRotation(), moved.getRotation());
            assertEquals(mount.beforeRender(null).getScale(), moved.getScale());
            model.getSkeletonInstance().enableFloatingOrigin(new Vector3d(30_000_000.25, 0, 0));
            assertEquals(30_000_003.25, metadata.resolve(model).getPreciseWorldPosition().x);
        }
    }

    @Test void lightPointCanMoveOrDisappearIndependentlyOfRootAndPoseVersion() {
        try (ModelInstance model = fixture()) {
            MCBackend.RootMetadata metadata = new MCBackend.RootMetadata();
            Vector3d light = new Vector3d(7.25, 9, 11);
            model.setRootTransformDriver(new RootTransformDriver() {
                @Override public void sampleRoot(float partialTick) {}
                @Override public Vector3d worldLightPosition() { return light; }
            });
            MCBackend.BackendTransform first = metadata.resolve(model);
            assertSame(first, metadata.resolve(model));
            light.x += .125;
            assertEquals(light, metadata.resolve(model).getPreciseWorldPosition());
            assertEquals(7.25, first.getPreciseWorldPosition().x);
            model.setRootTransformDriver(null);
            assertNull(metadata.resolve(model).getPreciseWorldPosition());
        }
    }

    @Test void movingHostUpdatesBoundsBeforeFrustumCulling() throws Exception {
        try (MCBackend backend = new MCBackend(); ModelInstance instance = fixture()) {
            instance.setRootTransformDriver(partialTick ->
                    instance.getSkeletonInstance().transformRootWorld(new Transform().translate(40f, 0f, 0f)));
            Frustum frustum = new Frustum(new Matrix4f(), new Matrix4f()) {
                @Override public boolean isVisible(AABB bounds) {
                    return bounds.minX > 39 && bounds.maxX < 41;
                }
            };
            IllegalStateException reachedDraw = new IllegalStateException("reached draw");
            BackendContext<MCBridge, BackendInstance, MCBackendContext, MCBackend.BackendTransform> renderable =
                    new BackendContext<>(new MCBridge(), instance, ignored -> { throw reachedDraw; }) {
                        @Override public MCBackend.BackendTransform beforeRender(MCBackendContext context) { return null; }
                    };
            MCBackendContext context = new MCBackendContext(null, new PoseStack(), null, null, null, frustum,
                    new Matrix4f(), new Matrix4f(), 0, null, null) {
                @Override public float getPartialTickFraction() { return 0.5f; }
            };
            assertSame(reachedDraw, assertThrows(IllegalStateException.class, () -> backend.render(renderable, context)));
        }
    }

    @Test void fallbackBoundsFollowHostPositionWithoutPoseVersionChanges() {
        try (ModelInstance instance = fixture()) {
            // Construction evaluates the bind pose. Simulate the missing pose that triggers host fallback.
            instance.getSkeletonInstance().getAbsoluteTransforms().clear();
            MCBackend.PoseBounds bounds = new MCBackend.PoseBounds(instance);
            assertNull(bounds.resolve(instance, null));
            Vector3f host = new Vector3f(1, 2, 3);
            AABB first = bounds.resolve(instance, host);
            assertSame(first, bounds.resolve(instance, host));
            AABB second = bounds.resolve(instance, host.set(5, 6, 7));
            assertEquals(1, first.minX);
            assertEquals(5, second.minX);
            assertEquals(7, second.maxZ);
            assertNull(bounds.resolve(instance, null));

            instance.getSkeletonInstance().transformRoot(new Transform().translate(5, 6, 7));
            instance.getSkeletonInstance().updateTransform();
            AABB evaluated = bounds.resolve(instance, host);
            assertEquals(5, evaluated.minX);
            assertSame(evaluated, bounds.resolve(instance, null));
            instance.getSkeletonInstance().enableFloatingOrigin(new Vector3d(30_000_000.25, 0, 0));
            assertEquals(30_000_005.25, bounds.resolve(instance, host).minX);
        }
    }

    @Test void fallbackBoundsKeepTheAuthoredExtentAndFrustumPadding() {
        try (ModelInstance instance = fixture(4)) {
            instance.getSkeletonInstance().getAbsoluteTransforms().clear();
            MCBackend.PoseBounds bounds = new MCBackend.PoseBounds(instance);
            AABB box = bounds.resolve(instance, new Vector3f(10, 0, 0));
            assertEquals(6, box.minX);
            assertEquals(14, box.maxX);
            assertEquals(24, bounds.resolve(instance, new Vector3f(20, 0, 0)).maxX);
        }
    }

    @Test void failedPoseSamplingRestoresTheCallersMatrixStack() throws Exception {
        try (var backend = new MCBackend(); var instance = fixture()) {
            var failure = new IllegalStateException("sample failed");
            ModelPoseBinding.install(instance, new cn.kycraft.lattice.rendering.models.uml.dynamic.PoseDriver() {
                @Override public void sample(float partialTick) { throw failure; }
            });
            var stack = new com.mojang.blaze3d.vertex.PoseStack(); stack.translate(2, 3, 4);
            var previous = new org.joml.Matrix4f(stack.last().pose());
            var renderable = new cn.kycraft.lattice.rendering.models.uml.backend.BackendContext<MCBridge, BackendInstance, MCBackendContext, MCBackend.BackendTransform>(
                    new MCBridge(), instance, ignored -> { throw new AssertionError("No GPU allocation expected"); }) {
                @Override public MCBackend.BackendTransform beforeRender(MCBackendContext context) { return null; }
            };
            var context = new MCBackendContext(null, stack, null, null, null, null,
                    new org.joml.Matrix4f(), new org.joml.Matrix4f(), 0, null, null) {
                @Override public float getPartialTickFraction() { return 0; }
            };
            assertSame(failure, assertThrows(IllegalStateException.class, () -> backend.render(renderable, context)));
            assertTrue(stack.clear(), "render failure must release its pushed pose");
            assertEquals(previous, stack.last().pose());
        }
    }

    @Test
    void ambientEnhancementIsNeutralizedForIris() {
        ModelInstance instance = fixture();
        instance.setAmbientLightEnhancement(2.25f);

        assertEquals(2.25f, MCBackend.effectiveAmbientLightEnhancement(instance, false));
        assertEquals(1f, MCBackend.effectiveAmbientLightEnhancement(instance, true));
    }

    @Test
    void cameraRelativeOriginRetainsSubBlockPrecisionAtTheWorldBorder() {
        Vector3f relative = MCBackend.cameraRelativeOrigin(
                new Vector3d(30_000_000.375, 96.125, -29_999_999.625),
                new Vec3(30_000_000.125, 95.875, -29_999_999.875));

        assertTrue(relative.equals(new Vector3f(0.25f), 0f),
                "double subtraction must happen before conversion to the float pose matrix");
    }

    @Test
    void freshlyConstructedInstanceEvaluatesAtTheBindPose() {
        ModelInstance instance = fixture();
        Vector3f min = new Vector3f(Float.MAX_VALUE);
        Vector3f max = new Vector3f(-Float.MAX_VALUE);

        assertTrue(MCBackend.scanEvaluatedBounds(instance, min, max),
                "the constructor performs an initial hierarchy evaluation");
        assertTrue(min.lengthSquared() < 1f && max.lengthSquared() < 1f,
                "an identity-pose two-bone chain stays near the origin");
    }

    @Test
    void boundsFollowPhysicallyDisplacedBonesInsteadOfTheBindPose() {
        ModelInstance instance = fixture();
        Bone root = instance.getModel().getSkeleton().getBones()[0];
        Bone child = instance.getModel().getSkeleton().getBones()[1];

        // Simulate a ragdoll tumble: physics writes LOCAL bone transforms that
        // drag the pose far away from the authored bind-pose volume.
        instance.getSkeletonInstance().transform(child,
                new Transform().translate(40f, -25f, 12f));
        instance.getSkeletonInstance().updateTransform();

        Vector3f min = new Vector3f(Float.MAX_VALUE);
        Vector3f max = new Vector3f(-Float.MAX_VALUE);
        assertTrue(MCBackend.scanEvaluatedBounds(instance, min, max));

        assertTrue(max.x >= 40f && min.y <= -25f && max.z >= 12f,
                "the visibility box must cover the displaced bone (" + min + " .. " + max + ")");

        // The bind-pose-only box would have missed it entirely.
        assertFalse(min.x > 0f && max.x < 1f && min.y > -1f,
                "bounds must not stay confined to the bind-pose volume");
    }

    @Test void boundsAreReusedOnlyWhileTheEvaluatedPoseIsUnchanged() {
        try (ModelInstance instance = fixture()) {
            MCBackend.PoseBounds cache = new MCBackend.PoseBounds(instance);
            AABB first = cache.resolve(instance, null);
            assertSame(first, cache.resolve(instance, null));
            instance.getSkeletonInstance().transform("child", new Transform().translate(12, 0, 0));
            instance.getSkeletonInstance().updateTransform();
            AABB shifted = cache.resolve(instance, null);
            assertEquals(12, shifted.maxX, .001);
            assertEquals(0, first.maxX, .001);
            assertSame(shifted, cache.resolve(instance, null));
        }
    }

    @Test void interpolationLodKeepsAllViewsConsistentAndRefreshesOnReentry() {
        AnimationLod lod = new AnimationLod(40, .1f, 3);
        assertFalse(lod.reduced(20 * 20, .01));
        assertFalse(lod.reduced(50 * 50, .2));
        assertTrue(lod.reduced(50 * 50, .03));
        AnimationLod.Tracker clock = new AnimationLod.Tracker();
        assertTrue(clock.observe(1, lod, true));
        assertFalse(clock.observe(2, lod, true));
        assertFalse(clock.observe(2, lod, false));
        assertTrue(clock.observe(3, lod, true));
        assertFalse(clock.observe(4, lod, true));
        assertFalse(clock.observe(5, lod, true));
        assertTrue(clock.observe(6, lod, true));
        assertTrue(clock.observe(9, lod, true));
    }

    private static ModelInstance fixture() {
        return fixture(0);
    }

    private static ModelInstance fixture(float width) {
        Bone root = new Bone("root", new Transform(), null);
        Bone child = new Bone("child", new Transform(), null);
        root.setChildren(new Bone[]{child});
        child.setParent(root);
        child.setChildren(new Bone[0]);
        Bone[] bones = {root, child};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        Vertex vertex = new Vertex(new Vector3f(), null);
        @SuppressWarnings("unchecked")
        Pair<Bone, Float>[] weights = new Pair[]{Pair.of(root, 1f)};
        vertex.setBinding(new BoneBinding(weights, BoneBindingFunc.BDEF, null));
        Vertex end = new Vertex(new Vector3f(width, 0, 0), null);
        end.setBinding(vertex.getBinding());
        Model model = new Model(new Vertex[]{vertex, end}, new Mesh[0], bones, skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
        return new ModelInstance(model, null, null, null, null, null);
    }
}
