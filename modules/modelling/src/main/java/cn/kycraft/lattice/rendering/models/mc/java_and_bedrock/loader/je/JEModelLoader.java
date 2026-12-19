package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.je;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.je.JEModelData;
import cn.kycraft.lattice.rendering.models.mc.util.ModelJson;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.DefaultOnMismatch;
import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Loader;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Processor;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.BiFunction;

public class JEModelLoader extends Loader<JsonObject, ResourceLocation, String> {

    private final Set<ResourceLocation> loadingStack = new HashSet<>();
    private final Set<ResourceLocation> loaded = new HashSet<>();
    private final Map<ResourceLocation, JEModelData> mergedDataCache = new HashMap<>();
    private final Map<ResourceLocation, HashMap<ResourceLocation, Model>> modelCache = new HashMap<>();
    private SourceManager<JsonObject> modelSourceManager;
    private static final Logger LOGGER = LoggerFactory.getLogger("JEPipeline");

    public void setModelSourceManager(SourceManager<JsonObject> manager) {
        this.modelSourceManager = manager;
    }

    @Override
    public void setSourceManager(SourceManager<?> sourceManager) {
        @SuppressWarnings("unchecked")
        SourceManager<JsonObject> casted = (SourceManager<JsonObject>) sourceManager;
        this.modelSourceManager = casted;
    }

    public JEModelLoader(String name) {
        super(name);
        registerProcessor("root", new JEModelLayer());
        registerProcessor("texture_layer", new JETextureLayer());
        registerProcessor("element_layer", new JEElementLayer());
        registerProcessor("directional_layer", new JEDirectionalLayerProcessor());
    }

    @Override
    public void build(HashMap<ResourceLocation, Model> resultMap) {
        SkeletonBuilder skeletonBuilder = getBones();
        
        skeletonBuilder.addBone("root", new Transform(), null, null);

        BiFunction<
                SkeletonBuilder.AnchorRecord,
                List<Bone>,
                BoneBinding
        > anchorBindingFunc = (anchorRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>();
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]),
                    null,
                    null
            );
        };

        BiFunction<
                SkeletonBuilder.VertexRecord,
                List<Bone>,
                BoneBinding
        > vertexBindingFunc = (vertexRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>();
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]),
                    null,
                    null
            );
        };

        Skeleton skeleton = skeletonBuilder.build(
                null,
                null,
                anchorBindingFunc,
                vertexBindingFunc
        );
        var components = (ModelComponents) getContext().getData("model_components");
        if (components != null && !components.isEmpty()) {
            skeleton = components.createSkeleton();
            var bindings = (java.util.Map<cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex, String>) getContext().getData("component_vertex_bones");
            for (var vertex : getVertices()) {
                String name = bindings.get(vertex);
                var bone = name == null ? skeleton.getRoot() : skeleton.getBoneMap().get(name);
                if (bone == null) throw new IllegalArgumentException(ModelComponents.KEY + ".bindings: missing bone " + name);
                vertex.setBinding(new BoneBinding(new Pair[]{Pair.of(bone, 1f)}, cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc.BDEF, null));
            }
            components.apply(skeleton);
        }

        Model model = new Model(
                getVertices().toArray(new Vertex[0]),
                getMeshes().toArray(new Mesh[0]),
                skeleton.getBones(),
                skeleton,
                materialSetBuilder().endMaterialSet(),
                MeshMode.QUADS,
                getData(),
                null
        );

        ResourceLocation identifier = (ResourceLocation) getContext().getData("identifier");
        if (identifier == null) {
            throw new IllegalStateException("identifier not set in context - model cannot be registered");
        }
        resultMap.put(identifier, model);
    }

    @Override
    public HashMap<ResourceLocation, Model> load(ResourceLocation source, JsonObject input) {

        if (loaded.contains(source)) {
            HashMap<ResourceLocation, Model> cached = modelCache.get(source);
            return cached != null ? new HashMap<>(cached) : new HashMap<>();
        }

        if (loadingStack.contains(source)) {
            LOGGER.error("[JELoader] CIRCULAR parent dependency detected: {}", source);
            throw new IllegalStateException("Circular parent dependency detected: " + source);
        }
        loadingStack.add(source);
        try {
            JEModelData modelData = JEModelData.fromJson(input);
            modelData.setIdentifier(source);

            HashMap<ResourceLocation, Model> resultMap = new HashMap<>();

            String parentPath = ModelJson.GSON.fromJson(input, ParentInput.class).parent;
            if (parentPath != null) {
                ResourceLocation parentLoc = ResourceLocation.parse(parentPath);

                if (modelSourceManager == null) {
                    throw new IllegalStateException("modelSourceManager not set - parent loading is unavailable");
                }
                Optional<JsonObject> parentJsonOpt;
                try {
                    parentJsonOpt = this.modelSourceManager.load(parentLoc);
                } catch (Exception e) {
                    LOGGER.error("[JELoader] failed to load parent resource: {}", parentLoc, e);
                    throw new IllegalStateException("Failed to load parent resource: " + parentLoc, e);
                }
                if (parentJsonOpt.isEmpty()) {
                    LOGGER.error("[JELoader] parent resource NOT FOUND: {}", parentLoc);
                    throw new IllegalStateException("Parent resource not found: " + parentLoc);
                }
                JsonObject parentJson = parentJsonOpt.get();

                HashMap<ResourceLocation, Model> parentResult = this.load(parentLoc, parentJson);
                resultMap.putAll(parentResult);

                JEModelData parentData = mergedDataCache.get(parentLoc);
                if (parentData != null) {
                    modelData.setParent(parentData);
                    modelData.mergeFromParent();
                } else {
                    LOGGER.warn("[JELoader] parentData NOT FOUND in mergedDataCache for {}", parentLoc);
                }
            }

            mergedDataCache.put(source, modelData);

            getContext().setData("modelData", modelData);
            getContext().setData("identifier", source);

            Processor<JsonObject> processor = (Processor<JsonObject>) this.getProcessors().get("root");
            if (processor == null) {
                throw new IllegalStateException("No root processor registered");
            }
            processor.walk(input, this.getContext());

            build(resultMap);
            modelCache.put(source, new HashMap<>(resultMap));
            clear();

            loaded.add(source);
            return resultMap;
        } catch (RuntimeException | Error failure) {
            clear();
            throw failure;
        } finally {
            loadingStack.remove(source);
        }
    }

    /**
     * Drops every cache derived from resource contents. Kept out of {@link #clear()} because
     * {@code load} calls that after each model and parent recursion / root deduplication depend on
     * these entries within one generation.
     */
    @Override
    public void beginResourceReload() {
        loadingStack.clear();
        loaded.clear();
        mergedDataCache.clear();
        modelCache.clear();
        clear();
        materialSetBuilder().clear();
    }

    @Override
    public boolean isValidInput(Object input) {
        return input instanceof JsonObject;
    }

    @Override
    public Texture loadTexture(Object textureIdentifier) {
        return null;
    }

    @Override
    public void clear() {
        super.clear();
    }
    private static final class ParentInput { @DefaultOnMismatch String parent; }
}
