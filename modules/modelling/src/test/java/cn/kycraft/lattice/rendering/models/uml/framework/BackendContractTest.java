package cn.kycraft.lattice.rendering.models.uml.framework;

import cn.kycraft.lattice.rendering.models.uml.backend.Backend;
import cn.kycraft.lattice.rendering.models.uml.backend.BackendContext;
import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.DummyModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPoseBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPublicationBatch;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPublicationCoordinator;
import cn.kycraft.lattice.rendering.models.uml.dynamic.PoseDriver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.render.RenderBackend;
import cn.kycraft.lattice.rendering.models.uml.framework.render.RenderContext;
import cn.kycraft.lattice.rendering.models.uml.framework.render.RenderableFactory;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.ModelRenderScheduling;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.ModelLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class BackendContractTest {
    @Test
    void replacingRenderableWithDummyReleasesOldContextWithoutAllocatingAnother() throws Exception {
        Resource resource = new Resource();
        Adapter adapter = new Adapter(instance -> resource);
        try (var ordinary = instance(); var dummy = new DummyModelInstance(); var backend = new TestBackend()) {
            backend.add("slot", adapter, ordinary);
            Context old = backend.lastCreated;
            adapter.factory = instance -> { throw new AssertionError("dummy allocated render resources"); };
            backend.add("slot", adapter, dummy);
            assertSame(old, backend.lastCreated);
            assertTrue(old.isClosed());
            assertEquals(1, resource.closes);
            assertEquals(List.of(ordinary), backend.released);
            assertFalse(backend.contains("slot"));
            assertFalse(ordinary.isClosed());
            assertFalse(dummy.isClosed());
        }
    }

    @Test
    void backendCreatesContextsWithoutBridgeRegistryAndReleasesReplacement() throws Exception {
        Resource first = new Resource(), second = new Resource();
        Adapter adapter = new Adapter(instance -> first);
        ModelInstance instance = instance();
        try (RenderBackend<Adapter, BackendContext<Adapter, Resource, Void, Void>, Void> backend = new TestBackend()) {
            backend.add("slot", adapter, instance);
            BackendContext<Adapter, Resource, Void, Void> old = backend.getRenderingObjects().get("slot");
            assertSame(first, old.apply());
            assertSame(first, old.apply());
            assertThrows(UnsupportedOperationException.class, () -> backend.getRenderingObjects().clear());
            adapter.factory = model -> second;
            backend.add("slot", adapter, instance);
            assertEquals(1, first.closes);
            assertEquals(1, ((TestBackend) backend).released.size());
            assertTrue(old.isClosed());
            assertThrows(IllegalStateException.class, old::apply);
            assertTrue(backend.remove("slot"));
            assertFalse(backend.remove("slot"));
            assertEquals(1, second.closes);
        }
    }

    @Test
    void failedPreparationKeepsPreviousMountAndClosesUnpublishedContext() throws Exception {
        Resource resource = new Resource();
        Adapter adapter = new Adapter(instance -> resource);
        ModelInstance instance = instance();
        try (TestBackend backend = new TestBackend()) {
            backend.add("slot", adapter, instance);
            Context old = backend.lastCreated;
            adapter.factory = model -> { throw new IllegalStateException("prepare"); };
            assertThrows(IllegalStateException.class, () -> backend.add("slot", adapter, instance));
            assertSame(old, backend.getRenderingObjects().get("slot"));
            assertTrue(backend.lastCreated.isClosed());
            assertFalse(old.isClosed());
            assertEquals(0, resource.closes);
        }
        assertEquals(1, resource.closes);
    }

    @Test
    void shutdownAttemptsEveryReleaseAndReportsFailures() throws Exception {
        Resource first = new Resource(), second = new Resource();
        first.fail = second.fail = true;
        TestBackend backend = new TestBackend();
        backend.add("first", new Adapter(instance -> first), instance());
        backend.add("second", new Adapter(instance -> second), instance());
        Exception failure = assertThrows(IllegalStateException.class, backend::close);
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(1, first.closes);
        assertEquals(1, second.closes);
        assertTrue(backend.isClosed());
        assertTrue(backend.getRenderingObjects().isEmpty());
        backend.close();
        assertThrows(IllegalStateException.class, () -> backend.add("third", new Adapter(instance -> first), instance()));
        assertThrows(IllegalStateException.class, () -> backend.renderAllObjects(null));
    }

    @Test
    void contextIsLazyAndDoesNotRecreateResourcesForPoseChanges() throws Exception {
        int[] creations = {0};
        Resource resource = new Resource();
        Adapter adapter = new Adapter(instance -> { creations[0]++; return resource; });
        RenderContext<Resource, Void, Void> context = new Context(adapter, instance());
        assertEquals(0, creations[0]);
        context.beforeRender(null);
        assertEquals(0, creations[0]);
        context.apply();
        context.getModelInstance().getSkeletonInstance().tick();
        context.apply();
        assertEquals(1, creations[0]);
        context.close();
        context.close();
        assertEquals(1, resource.closes);
    }

    @Test
    void pipelineRemovalReleasesEveryBackendAndRuntimeDespiteReleaseFailures() throws Exception {
        Resource first = new Resource(), second = new Resource();
        first.fail = second.fail = true;
        TestBackend a = new TestBackend(), b = new TestBackend();
        Adapter adapter = new Adapter(model -> first);
        ModelPipeLine<String, String> pipeline = pipeline(adapter, a, b);
        var publication = new ModelPublicationBatch<String>();
        publication.put(pipeline, Map.of("model", instance().getModel()));
        ModelInstance instance = pipeline.createInstance("model", "instance", null, null, null);
        ModelPoseBinding.install(instance, new PoseDriver() {});
        pipeline.addToRenderer("model", "instance", "bridge", "a");
        adapter.factory = model -> second;
        pipeline.addToRenderer("model", "instance", "bridge", "b");
        pipeline.setRendering("model", "instance", false);
        assertThrows(IllegalStateException.class, () -> pipeline.removeInstance("model", "instance"));
        assertTrue(a.getRenderingObjects().isEmpty());
        assertTrue(b.getRenderingObjects().isEmpty());
        assertFalse(pipeline.hasInstance("model", "instance"));
        assertNull(instance.getPoseDriver());
        assertTrue(ModelRenderScheduling.scheduler().shouldRender(instance));
        assertEquals(1, first.closes);
        assertEquals(1, second.closes);
        publication.close(); a.close(); b.close();
    }

    @Test
    void resourceReloadRetiresAllStaleInstancesEvenWhenOneReleaseFails() throws Exception {
        List<Resource> resources = new ArrayList<>();
        Adapter adapter = new Adapter(model -> {
            Resource resource = new Resource();
            resource.fail = true;
            resources.add(resource);
            return resource;
        });
        TestBackend a = new TestBackend(), b = new TestBackend();
        ModelPipeLine<String, String> pipeline = pipeline(adapter, a, b);
        var publication = new ModelPublicationBatch<String>();
        publication.put(pipeline, Map.of("model", instance().getModel()));
        for (String id : List.of("one", "two")) {
            pipeline.createInstance("model", id, null, null, null);
            pipeline.addToRenderer("model", id, "bridge", "a");
            pipeline.addToRenderer("model", id, "bridge", "b");
        }
        assertThrows(ModelPublicationCoordinator.PublicationCommittedException.class,
                () -> publication.put(pipeline, Map.of("model", instance().getModel())));
        assertTrue(a.getRenderingObjects().isEmpty());
        assertTrue(b.getRenderingObjects().isEmpty());
        assertFalse(pipeline.hasInstance("model", "one"));
        assertFalse(pipeline.hasInstance("model", "two"));
        assertEquals(4, resources.size());
        for (Resource resource : resources) assertEquals(1, resource.closes);
        publication.close(); a.close(); b.close();
    }

    @Test
    void publicationsRejectConflictsWithoutChangingEitherPipeline() throws Exception {
        TestBackend a = new TestBackend(), b = new TestBackend();
        Adapter adapter = new Adapter(ignored -> new Resource());
        var first = pipeline(adapter, a, b);
        var second = pipeline(adapter, a, b);
        var owner = new ModelPublicationBatch<String>();
        var other = new ModelPublicationBatch<String>();
        Model original = instance().getModel(), replacement = instance().getModel();
        try {
            owner.put(first, Map.of("shared", original));
            assertThrows(IllegalStateException.class, () -> other.publish(
                    Map.of(first, Map.of("shared", replacement), second, Map.of("new", replacement))));
            assertSame(original, first.getModel("shared"));
            assertNull(second.getModel("new"));
            assertThrows(IllegalStateException.class, () -> other.put(first, Map.of("shared", original)));
            assertThrows(IllegalStateException.class, () -> other.remove(first, "shared"));
            owner.close();
            other.put(first, Map.of("shared", replacement));
            assertSame(replacement, first.getModel("shared"));
            other.close();
            assertNull(first.getModel("shared"));
        } finally {
            owner.close(); other.close(); a.close(); b.close();
        }
    }

    @Test
    void pinnedSnapshotsObserveOneGenerationAcrossConcurrentCommits() throws Exception {
        TestBackend a = new TestBackend(), b = new TestBackend();
        Adapter adapter = new Adapter(ignored -> new Resource());
        var first = pipeline(adapter, a, b);
        var second = pipeline(adapter, a, b);
        var owner = new ModelPublicationBatch<String>();
        var coordinator = ModelPublicationCoordinator.global();
        Model old = instance().getModel(), fresh = instance().getModel();
        try (var executor = Executors.newSingleThreadExecutor()) {
            owner.publish(Map.of(first, Map.of("model", old), second, Map.of("model", old)));
            try (var pinned = coordinator.pin()) {
                long revision = pinned.modelRevision(first, "model");
                owner.publish(Map.of(first, Map.of("model", fresh), second, Map.of("model", fresh)));
                assertSame(old, pinned.getModel(first, "model"));
                assertSame(old, pinned.getModel(second, "model"));
                assertEquals(revision, pinned.modelRevision(first, "model"));
            }
            Future<?> reads = executor.submit(() -> {
                for (int i = 0; i < 5000; i++) {
                    try (var pinned = coordinator.pin()) {
                        assertSame(pinned.getModel(first, "model"), pinned.getModel(second, "model"));
                    }
                }
            });
            for (int i = 0; i < 200; i++) {
                Model model = i % 2 == 0 ? old : fresh;
                owner.publish(Map.of(first, Map.of("model", model), second, Map.of("model", model)));
            }
            reads.get(10, TimeUnit.SECONDS);
            var closed = coordinator.pin();
            closed.close();
            assertThrows(IllegalStateException.class, closed::generationNumber);
        } finally {
            owner.close(); a.close(); b.close();
        }
    }

    @Test
    void preparationFailureLeavesGenerationAndOwnershipUnchanged() throws Exception {
        TestBackend a = new TestBackend(), b = new TestBackend();
        var pipeline = pipeline(new Adapter(ignored -> new Resource()), a, b);
        var publication = new ModelPublicationBatch<String>();
        Model old = instance().getModel(), fresh = instance().getModel();
        try {
            publication.put(pipeline, Map.of("model", old));
            long generation;
            try (var pin = ModelPublicationCoordinator.global().pin()) { generation = pin.generationNumber(); }
            try (var registration = ModelPublicationCoordinator.global().onPrepare(preparation -> {
                throw new IllegalStateException("preparation");
            })) {
                assertThrows(IllegalStateException.class, () -> publication.put(pipeline, Map.of("model", fresh)));
            }
            assertSame(old, pipeline.getModel("model"));
            try (var pin = ModelPublicationCoordinator.global().pin()) { assertEquals(generation, pin.generationNumber()); }
            publication.put(pipeline, Map.of("model", fresh));
            assertSame(fresh, pipeline.getModel("model"));
        } finally {
            publication.close(); a.close(); b.close();
        }
    }

    @Test
    void notificationFailureReportsCommittedGenerationAndRejectsReentrantPublication() throws Exception {
        TestBackend a = new TestBackend(), b = new TestBackend();
        var pipeline = pipeline(new Adapter(ignored -> new Resource()), a, b);
        var publication = new ModelPublicationBatch<String>();
        Model old = instance().getModel(), fresh = instance().getModel();
        try {
            publication.put(pipeline, Map.of("model", old));
            int[] notifications = {0};
            try (var listener = pipeline.onModelChanged(change -> {
                notifications[0]++;
                assertThrows(IllegalStateException.class, () -> publication.put(pipeline, Map.of("model", old)));
                throw new IllegalStateException("listener");
            })) {
                var failure = assertThrows(ModelPublicationCoordinator.PublicationCommittedException.class,
                        () -> publication.put(pipeline, Map.of("model", fresh)));
                try (var pin = ModelPublicationCoordinator.global().pin()) {
                    assertEquals(pin.generationNumber(), failure.generationNumber());
                    assertSame(fresh, pin.getModel(pipeline, "model"));
                }
                assertEquals(1, notifications[0]);
            }
        } finally {
            publication.close(); a.close(); b.close();
        }
    }

    private static ModelPipeLine<String, String> pipeline(Adapter adapter, TestBackend a, TestBackend b) {
        adapter.allowLegacyRegistry = true;
        ModelLoader<Object, String, String> loader = new ModelLoader<>() {
            public Map<String, Model> load(String key, Object input) { throw new UnsupportedOperationException(); }
            public MaterialSetBuilder<String> materialSetBuilder() { throw new UnsupportedOperationException(); }
            public String getName() { return "test"; }
            public boolean isValidInput(Object input) { return false; }
            public HashMap<SourceType, HashMap<String, SourceManager<?>>> getSidedSources() { return new HashMap<>(); }
            public Texture loadTexture(Object key) { throw new UnsupportedOperationException(); }
        };
        return new ModelPipeLine.Builder<Object, Resource, String, String, String>()
                .withModelSource(new SourceManager<Object>(null, "test") {})
                .withLoader(loader).withBridge("bridge", adapter)
                .withBackend("a", a).withBackend("b", b).build();
    }

    private static final class Resource implements AutoCloseable {
        int closes;
        boolean fail;
        public void close() throws Exception {
            closes++;
            if (fail) throw new Exception("release");
        }
    }

    private static final class Context extends BackendContext<Adapter, Resource, Void, Void> {
        Context(Adapter adapter, ModelInstance instance) { super(adapter, instance, adapter.factory); }
        public Void beforeRender(Void ignored) { return null; }
    }

    private static final class TestBackend extends Backend<Adapter, Resource, Void, Void> {
        Context lastCreated;
        final List<ModelInstance> released = new ArrayList<>();
        @Override protected Context createContext(Adapter bridge, ModelInstance instance) {
            return lastCreated = new Context(bridge, instance);
        }
        @Override public void render(BackendContext<Adapter, Resource, Void, Void> context, Void ignored) {}
        @Override protected void onContextReleased(BackendContext<Adapter, Resource, Void, Void> context) {
            released.add(context.getModelInstance());
        }
    }

    private static final class Adapter implements Bridge<Resource> {
        RenderableFactory<Resource> factory;
        boolean allowLegacyRegistry;
        Adapter(RenderableFactory<Resource> factory) { this.factory = factory; }
        public HashMap<Vertex, Vertex> transformVertices(Model model, SkeletonInstance skeleton, Vertex[] vertices) { return new HashMap<>(); }
        public Mesh[] transformMeshes(Model model, SkeletonInstance skeleton, Mesh[] meshes) { return meshes; }
        public Resource getBackendRenderable(ModelInstance instance, HashMap<Vertex, Vertex> vertices, Mesh[] meshes) { return factory.createRenderable(instance); }
        public BoneBindingFunc getBoneBindingFunc(Model model, SkeletonInstance skeleton, Vertex vertex) { return vertex.getBinding().getFunc(); }
        public BackendContext<?, Resource, ?, ?> getBackendContext(ModelInstance instance) { throw new AssertionError("Backend must own context creation"); }
        public void setBackends(Map<String, Backend<?, Resource, ?, ?>> backends) {
            if (!allowLegacyRegistry) throw new AssertionError("No registry required");
        }
        public Map<String, Backend<?, Resource, ?, ?>> getBackends() { throw new AssertionError("No registry required"); }
    }

    private static ModelInstance instance() {
        Bone root = new Bone("root", new Transform(), null);
        root.setChildren(new Bone[0]);
        Skeleton skeleton = new Skeleton(new Bone[]{root}, root, new Anchor[0], null, new Transform());
        Model model = new Model(new Vertex[0], new Mesh[0], new Bone[]{root}, skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
        return new ModelInstance(model, null, null, null, null, null);
    }
}
