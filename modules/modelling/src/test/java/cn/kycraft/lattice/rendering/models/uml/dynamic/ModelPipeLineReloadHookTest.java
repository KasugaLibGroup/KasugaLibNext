package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.backend.Backend;
import cn.kycraft.lattice.rendering.models.uml.backend.BackendContext;
import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.ModelLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelPipeLineReloadHookTest {

    @Test
    void pipelineDelegatesResourceReloadToItsLoader() {
        RecordingLoader loader = new RecordingLoader();
        SourceManager<Object> sources = new SourceManager<>(cn.kycraft.lattice.rendering.models.mc.Constants.MODEL_TYPE, "sources") {};
        ModelPipeLine<String, String> pipeline = new ModelPipeLine.Builder<Object, Object, String, String, Object>()
                .withModelSource(sources)
                .withLoader(loader)
                .withBridge("bridge", new TestBridge())
                .withBackend("backend", new TestBackend())
                .build();

        pipeline.beginResourceReload();
        pipeline.beginResourceReload();
        assertEquals(2, loader.reloads.get());
    }

    @Test
    void publishedPipelineHasANoOpReloadHook() {
        TestBridge bridge = new TestBridge();
        TestBackend backend = new TestBackend();
        ModelPipeLine<String, String> pipeline = new ModelPipeLine.PublishedBuilder<String, String, Object>()
                .withBridge("bridge", bridge)
                .withBackend("backend", backend)
                .build();
        assertDoesNotThrow(pipeline::beginResourceReload);
    }

    private static final class RecordingLoader implements ModelLoader<Object, String, Object> {
        final AtomicInteger reloads = new AtomicInteger();

        @Override
        public Map<String, Model> load(String identifier, Object input) {
            return Map.of();
        }

        @Override
        public MaterialSetBuilder<Object> materialSetBuilder() {
            return new MaterialSetBuilder<>(this);
        }

        @Override
        public String getName() {
            return "recording";
        }

        @Override
        public boolean isValidInput(Object input) {
            return true;
        }

        @Override
        public HashMap<SourceType, HashMap<String, SourceManager<?>>> getSidedSources() {
            return new HashMap<>();
        }

        @Override
        public Texture loadTexture(Object textureIdentifier) {
            return null;
        }

        @Override
        public void beginResourceReload() {
            reloads.incrementAndGet();
        }
    }

    private static final class TestBridge implements Bridge<Object> {
        @Override
        public HashMap<Vertex, Vertex> transformVertices(Model model, SkeletonInstance skeleton, Vertex[] vertices) {
            return new HashMap<>();
        }

        @Override
        public Mesh[] transformMeshes(Model model, SkeletonInstance skeleton, Mesh[] meshes) {
            return meshes;
        }

        @Override
        public Object getBackendRenderable(ModelInstance modelInstance, HashMap<Vertex, Vertex> vertices, Mesh[] meshes) {
            return new Object();
        }

        @Override
        public BoneBindingFunc getBoneBindingFunc(Model model, SkeletonInstance skeleton, Vertex vertex) {
            return vertex.getBinding().getFunc();
        }

        @Override
        public BackendContext<?, Object, ?, ?> getBackendContext(ModelInstance instance) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setBackends(Map<String, Backend<?, Object, ?, ?>> backends) {
        }

        @Override
        public Map<String, Backend<?, Object, ?, ?>> getBackends() {
            return Map.of();
        }
    }

    private static final class TestBackend extends Backend<TestBridge, Object, Void, Void> {
        @Override
        public void render(BackendContext<TestBridge, Object, Void, Void> renderable, Void renderContext) {
        }
    }
}
