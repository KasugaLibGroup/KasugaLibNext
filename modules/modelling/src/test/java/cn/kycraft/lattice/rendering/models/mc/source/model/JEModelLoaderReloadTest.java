package cn.kycraft.lattice.rendering.models.mc.source.model;

import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.je.JEModelLoader;
import cn.kycraft.lattice.rendering.models.mc.source.model.json.JsonModelSourceManager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.je.JEModelData;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Context;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Layer;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class JEModelLoaderReloadTest {

    private static final ResourceLocation A = ResourceLocation.fromNamespaceAndPath("test", "a.json");
    private static final ResourceLocation B = ResourceLocation.fromNamespaceAndPath("test", "b.json");
    private static final ResourceLocation C = ResourceLocation.fromNamespaceAndPath("test", "c.json");

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static Map<ResourceLocation, JsonObject> sources() {
        return new HashMap<>();
    }

    private static JEModelLoader loader(Map<ResourceLocation, JsonObject> files) {
        JsonModelSourceManager manager = new JsonModelSourceManager("in_memory");
        manager.registerSource(new MapSource("in_memory", files));
        JEModelLoader loader = new JEModelLoader("je_test");
        loader.setSourceManager(manager);
        return loader;
    }

    private static String guiLight(Model model) {
        return ((JEModelData) model.getModelData()).getGuiLight();
    }

    @Test
    void sameGenerationReturnsSameModelAndBeginResourceReloadReparses() {
        Map<ResourceLocation, JsonObject> files = sources();
        files.put(B, json("{\"gui_light\":\"front\"}"));
        JEModelLoader loader = loader(files);

        Model first = loader.load(B, files.get(B)).get(B);
        assertNotNull(first);
        assertEquals("front", guiLight(first));

        // Within one generation the same root must return the cached Model reference.
        Model cached = loader.load(B, files.get(B)).get(B);
        assertSame(first, cached);

        files.put(B, json("{\"gui_light\":\"back\"}"));
        loader.beginResourceReload();
        Model refreshed = loader.load(B, files.get(B)).get(B);
        assertNotSame(first, refreshed);
        assertEquals("back", guiLight(refreshed));
    }

    @Test
    void sharedParentIsDeduplicatedWithinGenerationAndRefreshedInNext() {
        Map<ResourceLocation, JsonObject> files = sources();
        files.put(B, json("{\"gui_light\":\"front\"}"));
        files.put(A, json("{\"parent\":\"test:b.json\"}"));
        files.put(C, json("{\"parent\":\"test:b.json\"}"));
        JEModelLoader loader = loader(files);

        Map<ResourceLocation, Model> firstA = loader.load(A, files.get(A));
        Map<ResourceLocation, Model> firstC = loader.load(C, files.get(C));
        assertTrue(firstA.containsKey(A) && firstA.containsKey(B));
        assertEquals(2, firstC.size());
        assertSame(firstA.get(B), firstC.get(B), "shared parent must reuse the same Model reference");
        assertEquals("front", guiLight(firstA.get(A)));

        Map<ResourceLocation, Model> merged = new HashMap<>();
        LatticeModelManager.mergePrepared(merged, firstA, A);
        LatticeModelManager.mergePrepared(merged, firstC, C);
        assertEquals(3, merged.size());

        files.put(B, json("{\"gui_light\":\"back\"}"));
        loader.beginResourceReload();
        Map<ResourceLocation, Model> secondA = loader.load(A, files.get(A));
        Map<ResourceLocation, Model> secondC = loader.load(C, files.get(C));
        assertNotSame(firstA.get(B), secondA.get(B));
        assertSame(secondA.get(B), secondC.get(B));
        assertEquals("back", guiLight(secondA.get(A)));
        assertEquals("back", guiLight(secondC.get(C)));
    }

    @Test
    void failedLoadDoesNotPoisonTheNextAttemptOrTheStack() {
        Map<ResourceLocation, JsonObject> files = sources();
        files.put(A, json("{\"parent\":\"test:b.json\"}"));
        JEModelLoader loader = loader(files);

        assertThrows(IllegalStateException.class, () -> loader.load(A, files.get(A)));

        // Providing the missing parent in the same generation must succeed: the failed source
        // was removed from loadingStack and partial builder state was cleared.
        files.put(B, json("{\"gui_light\":\"front\"}"));
        Map<ResourceLocation, Model> recovered = loader.load(A, files.get(A));
        assertTrue(recovered.containsKey(A) && recovered.containsKey(B));
        assertEquals("front", guiLight(recovered.get(A)));
    }

    @Test
    void circularParentIsDetectedAndRecoversAfterReload() {
        Map<ResourceLocation, JsonObject> files = sources();
        files.put(A, json("{\"parent\":\"test:b.json\"}"));
        files.put(B, json("{\"parent\":\"test:a.json\"}"));
        JEModelLoader loader = loader(files);
        assertThrows(IllegalStateException.class, () -> loader.load(A, files.get(A)));

        files.put(B, json("{\"gui_light\":\"front\"}"));
        loader.beginResourceReload();
        Map<ResourceLocation, Model> recovered = loader.load(A, files.get(A));
        assertTrue(recovered.containsKey(A) && recovered.containsKey(B));
        assertEquals("front", guiLight(recovered.get(A)));
    }

    @Test
    void textureProcessorRunsAgainForTheNextGeneration() {
        Map<ResourceLocation, JsonObject> files = sources();
        files.put(A, json("{\"textures\":{\"0\":\"lattice:je/test_uv\"}}"));
        JEModelLoader loader = loader(files);
        AtomicInteger textureLayerRuns = new AtomicInteger();
        loader.registerProcessor("texture_layer", new RecordingTextureLayer(textureLayerRuns));

        loader.load(A, files.get(A));
        loader.load(A, files.get(A));
        assertEquals(1, textureLayerRuns.get(), "cache hit in the same generation must not rerun processors");

        loader.beginResourceReload();
        loader.load(A, files.get(A));
        assertEquals(2, textureLayerRuns.get(), "a new generation must re-run the texture processor");
    }

    @Test
    void readinessGateTracksOwnerReloads() {
        Object owner = new Object();
        Object other = new Object();
        ModelResourceReadiness.beginReload(owner);
        assertEquals(ModelResourceReadiness.State.RELOADING, ModelResourceReadiness.state());
        ModelResourceReadiness.completeReload(owner, false);
        assertEquals(ModelResourceReadiness.State.FAILED, ModelResourceReadiness.state());
        assertFalse(ModelResourceReadiness.isReady());

        ModelResourceReadiness.beginReload(owner);
        ModelResourceReadiness.beginReload(other);
        ModelResourceReadiness.completeReload(owner, true);
        assertEquals(ModelResourceReadiness.State.RELOADING, ModelResourceReadiness.state(),
                "another pending owner must keep the gate closed");
        ModelResourceReadiness.completeReload(other, true);
        assertEquals(ModelResourceReadiness.State.READY, ModelResourceReadiness.state());
        assertTrue(ModelResourceReadiness.isReady());
    }

    private static final class RecordingTextureLayer extends Layer<JEModelData> {
        private final AtomicInteger runs;

        private RecordingTextureLayer(AtomicInteger runs) {
            this.runs = runs;
        }

        @Override
        public void process(JEModelData modelData, Context context) {
            runs.incrementAndGet();
        }
    }

    private static final class MapSource implements Source<ResourceLocation, JsonObject> {
        private final String name;
        private final Map<ResourceLocation, JsonObject> files;

        private MapSource(String name, Map<ResourceLocation, JsonObject> files) {
            this.name = name;
            this.files = files;
        }

        @Override
        public Optional<JsonObject> getInput(ResourceLocation input) {
            return Optional.ofNullable(files.get(input));
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public Class<ResourceLocation> getInputType() {
            return ResourceLocation.class;
        }

        @Override
        public Class<JsonObject> getOutputType() {
            return JsonObject.class;
        }

        @Override
        public boolean isValidInput(Object input) {
            return input instanceof ResourceLocation;
        }
    }
}
