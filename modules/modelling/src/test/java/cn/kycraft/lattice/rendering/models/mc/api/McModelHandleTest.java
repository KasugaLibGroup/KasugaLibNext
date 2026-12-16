package cn.kycraft.lattice.rendering.models.mc.api;

import cn.kycraft.lattice.rendering.models.mc.backend.schedule.ModelRenderScheduler;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPoseBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.PoseDriver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RebindablePoseDriver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RebindableRootTransformDriver;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McModelHandleTest {
    @Test void anchorReceiverDetachesByIdentityAndIsReleasedOnUnmount() {
        ModelInstance instance = fixture(null);
        instance.getModel().getSkeleton().defineAnchor("grip", instance.getModel().getSkeleton().getRoot(), new Transform());
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE, pose -> instance, loc -> null);
        assertTrue(handle.mount());
        AtomicInteger calls = new AtomicInteger();
        java.util.function.BiConsumer<String, Transform> receiver = (name, transform) -> calls.incrementAndGet();
        assertTrue(handle.attachToAnchor("grip", receiver)); assertTrue(handle.attachToAnchor("grip", receiver));
        instance.tick(0); assertEquals(1, calls.get());
        assertTrue(handle.detachFromAnchor("grip", receiver)); assertFalse(handle.detachFromAnchor("grip", receiver));
        instance.tick(0); assertEquals(1, calls.get());
        handle.attachToAnchor("grip", receiver); handle.unmount();
        instance.tick(0); assertEquals(1, calls.get()); handle.destroy();
    }
    @Test
    void handleCanBeDestroyedBeforeGlobalPipelinesInitialize() {
        McModelHandle handle = McModelHandle.of(
                ResourceLocation.fromNamespaceAndPath("test", "missing.obj"), null,
                ResourceLocation.fromNamespaceAndPath("test", "early"), null);
        assertFalse(handle.mount());
        handle.destroy(); assertFalse(handle.mount());
    }
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath("test", "model");
    private static final ResourceLocation INSTANCE =
            ResourceLocation.fromNamespaceAndPath("test", "instance");

    @Test
    void poseOperationsAreBufferedUntilTheResourcePublishes() {
        AtomicBoolean published = new AtomicBoolean(false);
        AtomicInteger bindCount = new AtomicInteger();
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> {
                    if (!published.get()) return null;
                    bindCount.incrementAndGet();
                    return fixture(pose);
                },
                loc -> null);

        // Resource unpublished: setters buffer, mount fails.
        assertFalse(handle.mount());
        handle.setPos(1f, 2f, 3f);
        assertFalse(handle.isMounted());

        published.set(true);
        assertTrue(handle.mount());
        assertTrue(handle.isMounted());
        assertEquals(1, bindCount.get(), "binding must happen exactly once");

        assertEquals(new Vec3(1d, 2d, 3d), handle.getPos(),
                "the pose buffered before publication must be applied on mount");

        // Mounted edits flush immediately and survive remount cycles.
        handle.move(new Vec3(0.5f, 0f, 0f));
        assertEquals(new Vec3(1.5d, 2d, 3d), handle.getPos());
    }

    @Test
    void worldPositionApiSurvivesFloatingOriginActivation() {
        ModelInstance instance = fixture(new Transform().translate(100f, 20f, -30f));
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);
        assertTrue(handle.mount());

        instance.getSkeletonInstance().enableFloatingOrigin();
        assertEquals(new Vec3(100d, 20d, -30d), handle.getPos());

        handle.setPos(101.25, 21.5, -29.75);
        assertEquals(new Vec3(101.25, 21.5, -29.75), handle.getPos());
        assertEquals(new org.joml.Vector3f(1.25f, 1.5f, 0.25f),
                instance.getSkeletonInstance().getTransform().getPosition());

        handle.rotateByDegrees(0f, 45f, 0f);
        assertEquals(new Vec3(101.25, 21.5, -29.75), handle.getPos(),
                "rotation must preserve the exact world-space root position");
    }

    @Test
    void mountIsIdempotentAndReusesTheSameInstance() {
        ModelInstance instance = fixture(null);
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);
        assertTrue(handle.mount());
        assertTrue(handle.mount());
        assertSame(instance, handle.instance());
    }

    @Test
    void remountRebindsRootAndPoseBindingIndependentlyAndClearsOldSlots() {
        ModelInstance previous = fixture(null);
        ModelInstance fresh = fixture(null);
        AtomicInteger binds = new AtomicInteger();
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> binds.getAndIncrement() == 0 ? previous : fresh, loc -> null);
        CountingPoseDriver poseDriver = new CountingPoseDriver();
        CountingRootDriver rootDriver = new CountingRootDriver();
        ModelPoseBinding poseBinding = ModelPoseBinding.install(previous, poseDriver);
        assertTrue(handle.mount());
        previous.setRootTransformDriver(rootDriver);

        assertTrue(handle.unmount());
        assertTrue(handle.mount());

        assertNull(previous.getPoseDriver(), "the retired instance must not retain the pose owner");
        assertNull(previous.getRootTransformDriver(), "the retired instance must not retain the root owner");
        assertSame(poseBinding, fresh.getPoseDriver());
        assertSame(rootDriver, fresh.getRootTransformDriver());
        assertEquals(1, poseDriver.rebinds);
        assertEquals(1, rootDriver.rebinds);
        assertSame(fresh, poseDriver.destination);
        assertSame(fresh, rootDriver.destination);
    }

    @Test
    void detachedOldInstanceCanStillRestoreBothDriversAfterPipelineClose() {
        ModelInstance previous = fixture(null);
        ModelInstance fresh = fixture(null);
        AtomicInteger binds = new AtomicInteger();
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> binds.getAndIncrement() == 0 ? previous : fresh, loc -> null);
        CountingPoseDriver poseSource = new CountingPoseDriver();
        ModelPoseBinding poseBinding = ModelPoseBinding.install(previous, poseSource);
        CountingRootDriver rootDriver = new CountingRootDriver();
        previous.setRootTransformDriver(rootDriver);
        assertTrue(handle.mount());

        assertTrue(handle.unmount());
        previous.close();
        assertNull(previous.getPoseDriver());
        assertNull(previous.getRootTransformDriver());
        assertFalse(poseBinding.isClosed(), "pipeline close must not terminal-close the restorable binding");

        assertTrue(handle.mount());

        assertSame(poseBinding, fresh.getPoseDriver());
        assertSame(rootDriver, fresh.getRootTransformDriver());
        assertEquals(1, poseSource.rebinds);
        assertEquals(1, rootDriver.rebinds);
    }

    @Test
    void ambientLightEnhancementIsBufferedAndCanBeDisabled() {
        ModelInstance instance = fixture(null);
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);

        handle.setAmbientLightEnhancement(2.25f);
        assertEquals(2.25f, handle.ambientLightEnhancement());
        assertTrue(handle.mount());
        assertEquals(2.25f, instance.getAmbientLightEnhancement());

        handle.disableAmbientLightEnhancement();
        assertEquals(1f, instance.getAmbientLightEnhancement());
        assertThrows(IllegalArgumentException.class,
                () -> handle.setAmbientLightEnhancement(Float.NaN));
    }

    @Test
    void explicitLightingSurvivesResourceReplacementWithoutChangingAnotherInstance() {
        ModelInstance first = fixture(null);
        ModelInstance replacement = fixture(null);
        ModelInstance unrelated = fixture(null);
        AtomicInteger calls = new AtomicInteger();
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> calls.getAndIncrement() == 0 ? first : replacement, ignored -> null);

        handle.setLightingMode(ModelLightingMode.BLOCK);
        assertTrue(handle.mount());
        assertEquals(ModelLightingMode.BLOCK, first.getLightingMode());
        assertEquals(ModelLightingMode.PBR, unrelated.getLightingMode());
        assertTrue(handle.unmount());
        assertTrue(handle.mount());
        assertEquals(ModelLightingMode.BLOCK, replacement.getLightingMode());
        handle.setLightingMode(ModelLightingMode.PBR);
        assertEquals(ModelLightingMode.PBR, replacement.getLightingMode());
        assertThrows(NullPointerException.class, () -> handle.setLightingMode(null));
        handle.destroy();
    }

    @Test
    void vanillaSchedulingGatesVisibilityThroughMarks() {
        ModelInstance instance = fixture(null);
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);
        assertTrue(handle.mount());
        handle.scheduleVanillaRenderer();

        assertFalse(handle.shown(), "no mark yet — vanilla culled the host this frame");
        handle.markRenderedThisFrame();
        assertTrue(handle.shown(), "the renderer ran, so the model must render");
        ModelRenderScheduler.flipFrame();
        assertTrue(handle.shown());
        ModelRenderScheduler.flipFrame();
        assertFalse(handle.shown(), "next frame without a fresh mark is culled again");

        handle.scheduleAlways();
        assertTrue(handle.shown());
        ModelRenderScheduler.detach(instance);
    }

    @Test
    void manualHideShowOverridesEverythingElse() {
        ModelInstance instance = fixture(null);
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);
        assertTrue(handle.mount());
        handle.hide();
        assertFalse(handle.shown());
        handle.markRenderedThisFrame();
        assertFalse(handle.shown(), "manual hide wins over vanilla marks");
        handle.show();
        assertTrue(handle.shown());
        ModelRenderScheduler.detach(instance);
    }

    @Test
    void unmountDropsStateButDestroyRemovesTheInstance() {
        ModelInstance instance = fixture(null);
        McModelHandle handle = McModelHandle.custom(MODEL, null, INSTANCE,
                pose -> instance, loc -> null);
        assertTrue(handle.mount());
        PoseDriver driver = new PoseDriver() {};
        handle.setAnimationDriver(driver);
        assertSame(instance, handle.instance());
        assertTrue(instance.getPoseDriver() instanceof ModelPoseBinding);
        assertSame(driver, ((ModelPoseBinding) instance.getPoseDriver()).source());
        assertTrue(handle.unmount());
        assertNull(handle.instance());
        assertFalse(handle.unmount(), "unmount on an unmounted handle is a no-op");

        handle.destroy();
        assertFalse(handle.isMounted());
        assertThrows(IllegalStateException.class, handle::tickLoop);
    }

    private static ModelInstance fixture(Transform rootPose) {
        Bone root = new Bone("root", new Transform(), null);
        root.setChildren(new Bone[0]);
        Skeleton skeleton = new Skeleton(new Bone[]{root}, root,
                new Anchor[0], null, rootPose == null ? new Transform() : rootPose.copy());
        Model model = new Model(new Vertex[0], new Mesh[0], new Bone[]{root},
                skeleton, new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
        ModelInstance instance = new ModelInstance(model, null, null, null, null, null);
        if (rootPose != null) instance.getSkeletonInstance().transformRoot(rootPose.copy());
        return instance;
    }

    private static final class CountingPoseDriver implements RebindablePoseDriver {
        private int rebinds;
        private ModelInstance destination;

        @Override
        public void rebind(ModelInstance fresh) {
            rebinds++;
            destination = fresh;
        }
    }

    private static final class CountingRootDriver implements RebindableRootTransformDriver {
        private int rebinds;
        private ModelInstance destination;

        @Override
        public ModelInstance owner() {
            return destination;
        }

        @Override
        public void sampleRoot(float partialTick) {
        }

        @Override
        public void rebind(ModelInstance fresh) {
            rebinds++;
            destination = fresh;
            fresh.setRootTransformDriver(this);
        }
    }
}
