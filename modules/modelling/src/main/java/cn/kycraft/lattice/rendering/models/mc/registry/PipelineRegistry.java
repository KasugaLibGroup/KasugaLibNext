package cn.kycraft.lattice.rendering.models.mc.registry;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.backend.BackendInstance;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBackend;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBridge;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.be.BEModelLoader;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.je.JEModelLoader;
import cn.kycraft.lattice.rendering.models.mc.source.model.LatticePipeLineRouter;
import cn.kycraft.lattice.rendering.models.mc.source.model.json.FileJsonModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.json.JarJsonModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.json.JsonModelSourceManager;
import cn.kycraft.lattice.rendering.models.mc.source.model.str.FileStrModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.str.JarStrModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.str.StrModelSourceManager;
import cn.kycraft.lattice.rendering.models.mc.source.model.zip.FileZipModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.zip.JarZipModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.zip.ZipModelSourceManager;
import cn.kycraft.lattice.rendering.models.mc.source.model.binary.BinaryModelSourceManager;
import cn.kycraft.lattice.rendering.models.mc.source.model.binary.FileBinaryModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.model.binary.JarBinaryModelSource;
import cn.kycraft.lattice.rendering.models.mc.source.texture.CombinedTextureManager;
import cn.kycraft.lattice.rendering.models.mc.typo.KsgObjLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.KsgPmxLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.KsgGltfLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.fmt.FmtArchiveLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.fmt.FmtBinaryLoader;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipHelper;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipResource;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine;
import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyCache;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class PipelineRegistry {

    public static final String BE = "be";
    public static final String JE = "je";
    public static final String JAVA_ENTITY = "java_entity";
    public static final String OBJ = "obj";
    public static final String PMX = "pmx";
    public static final String GLTF = "gltf";
    public static final String BBMODEL = "bbmodel";
    public static final String FMT_ARCHIVE = "fmt_archive";
    public static final String FMT_BINARY = "fmt_binary";
    public static final String ASSEMBLY = "assembly";

    private static final Map<String, ModelPipeLine<ResourceLocation, ResourceLocation>> PIPELINES =
            new ConcurrentHashMap<>();

    private static final Map<String, String> BUILTIN_ROUTES = new LinkedHashMap<>();
    static {
        BUILTIN_ROUTES.put(".geo.json", BE);
        BUILTIN_ROUTES.put(".obj", OBJ);
        BUILTIN_ROUTES.put(".mmd.zip", PMX);
        BUILTIN_ROUTES.put(".glb", GLTF);
        BUILTIN_ROUTES.put(".gltf", GLTF);
        BUILTIN_ROUTES.put(".json", JE);
        BUILTIN_ROUTES.put(".java", JAVA_ENTITY);
        BUILTIN_ROUTES.put(".bbmodel", BBMODEL);
        BUILTIN_ROUTES.put(".mtb", FMT_ARCHIVE);
        BUILTIN_ROUTES.put(".fmtb", FMT_ARCHIVE);
        BUILTIN_ROUTES.put(".bob", FMT_BINARY);
        BUILTIN_ROUTES.put(".beo", FMT_BINARY);
        BUILTIN_ROUTES.put(".fmf", FMT_BINARY);
    }

    private static LatticePipeLineRouter router;

    private static MCBackend backend;
    private static KsgPmxLoader pmxLoader;
    private static KsgGltfLoader gltfLoader;
    private static McModelAssemblies assemblies;

    private static ModelPipeLine<ResourceLocation, ResourceLocation> bePipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> jePipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> objPipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> pmxPipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> gltfPipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> bbmodelPipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> fmtArchivePipeline;
    private static ModelPipeLine<ResourceLocation, ResourceLocation> fmtBinaryPipeline;

    private PipelineRegistry() {
    }

    public static void registerBuiltins(CombinedTextureManager textures) {
        JsonModelSourceManager jsonSource = new JsonModelSourceManager("json");
        StrModelSourceManager strSource = new StrModelSourceManager("str");
        ZipModelSourceManager zipSource = new ZipModelSourceManager("zip");
        BinaryModelSourceManager binarySource = new BinaryModelSourceManager("binary");

        jsonSource.registerSource(new FileJsonModelSource("file_json"));
        jsonSource.registerSource(new JarJsonModelSource("jar_json"));
        strSource.registerSource(new FileStrModelSource("file_str"));
        strSource.registerSource(new JarStrModelSource("jar_str"));
        zipSource.registerSource(new FileZipModelSource("file_zip"));
        zipSource.registerSource(new JarZipModelSource("jar_zip"));
        binarySource.registerSource(new FileBinaryModelSource("file_binary"));
        binarySource.registerSource(new JarBinaryModelSource("jar_binary"));

        MCBridge bridge = new MCBridge();
        backend = new MCBackend();

        bePipeline = new ModelPipeLine.Builder<JsonObject, BackendInstance, ResourceLocation,
                ResourceLocation, String>()
                .withModelSource(jsonSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new BEModelLoader("be_model", Lattice.MODID))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(BE, bePipeline);

        jePipeline = new ModelPipeLine.Builder<JsonObject, BackendInstance, ResourceLocation,
                ResourceLocation, String>()
                .withModelSource(jsonSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new JEModelLoader("je_model"))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(JE, jePipeline);

        register(JAVA_ENTITY, new ModelPipeLine.PublishedBuilder<ResourceLocation, ResourceLocation, BackendInstance>()
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build());

        objPipeline = new ModelPipeLine.Builder<String, BackendInstance, ResourceLocation,
                ResourceLocation, String>()
                .withModelSource(strSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new KsgObjLoader("obj_model"))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(OBJ, objPipeline);

        pmxLoader = new KsgPmxLoader("pmx_model");
        pmxPipeline = new ModelPipeLine.Builder<ZipHelper, BackendInstance, ResourceLocation,
                ResourceLocation, ZipResource>()
                .withModelSource(zipSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(pmxLoader)
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(PMX, pmxPipeline);

        gltfLoader = new KsgGltfLoader("gltf_model");
        gltfPipeline = new ModelPipeLine.Builder<byte[], BackendInstance, ResourceLocation,
                ResourceLocation, Object>()
                .withModelSource(binarySource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(gltfLoader)
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(GLTF, gltfPipeline);

        bbmodelPipeline = new ModelPipeLine.Builder<String, BackendInstance, ResourceLocation,
                ResourceLocation, Integer>()
                .withModelSource(strSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new KsgBbModelLoader("bbmodel"))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(BBMODEL, bbmodelPipeline);

        fmtArchivePipeline = new ModelPipeLine.Builder<ZipHelper, BackendInstance, ResourceLocation,
                ResourceLocation, Integer>()
                .withModelSource(zipSource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new FmtArchiveLoader("fmt_archive"))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(FMT_ARCHIVE, fmtArchivePipeline);

        fmtBinaryPipeline = new ModelPipeLine.Builder<byte[], BackendInstance, ResourceLocation,
                ResourceLocation, Integer>()
                .withModelSource(binarySource)
                .withSidedSource(textures.getType(), "mc_layer_0", textures)
                .withLoader(new FmtBinaryLoader("fmt_binary"))
                .withBridge("mc_bridge", bridge)
                .withBackend("mc_backend", backend)
                .build();
        register(FMT_BINARY, fmtBinaryPipeline);
        var assembled = new ModelPipeLine.PublishedBuilder<ResourceLocation, ResourceLocation, BackendInstance>()
                .withBridge("mc_bridge", bridge).withBackend("mc_backend", backend).build();
        register(ASSEMBLY, assembled);
        assemblies = new McModelAssemblies(assembled, LatticeModelPipelines::publishedSource, new ModelAssemblyCache());
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> be() {
        return bePipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> je() {
        return jePipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> obj() {
        return objPipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> pmx() {
        return pmxPipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> gltf() {
        return gltfPipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> bbmodel() {
        return bbmodelPipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> fmtArchive() {
        return fmtArchivePipeline;
    }

    public static ModelPipeLine<ResourceLocation, ResourceLocation> fmtBinary() {
        return fmtBinaryPipeline;
    }

    public static MCBackend backend() {
        return backend;
    }

    public static KsgPmxLoader pmxLoader() {
        return pmxLoader;
    }

    public static KsgGltfLoader gltfLoader() {
        return gltfLoader;
    }

    @Nullable public static McModelAssemblies assemblies() { return assemblies; }
    public static boolean isInitialized() { return router != null; }

    /** Snapshot of every registered pipeline, used to invalidate loader caches on a new resource generation. */
    public static java.util.Collection<ModelPipeLine<ResourceLocation, ResourceLocation>> pipelines() {
        return java.util.List.copyOf(PIPELINES.values());
    }

    public static void register(String id, ModelPipeLine<ResourceLocation, ResourceLocation> pipeline) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(pipeline, "pipeline");
        ModelPipeLine<ResourceLocation, ResourceLocation> previous = PIPELINES.putIfAbsent(id, pipeline);
        if (previous != null && previous != pipeline) {
            throw new IllegalStateException("Pipeline '" + id + "' is already registered to a different pipeline");
        }
    }

    @Nullable
    public static ModelPipeLine<ResourceLocation, ResourceLocation> get(String id) {
        if (id == null) {
            return null;
        }
        return PIPELINES.get(id);
    }

    public static boolean has(String id) {
        return id != null && PIPELINES.containsKey(id);
    }

    public static void registerDefaultRoutes(LatticePipeLineRouter router) {
        PipelineRegistry.router = router;
        BUILTIN_ROUTES.forEach((extension, id) ->
                router.registerByExtension(extension, () -> get(id)));
    }

    public static void registerRoute(LatticePipeLineRouter router, String extension, String id) {
        router.registerByExtension(extension, () -> get(id));
    }

    @Nullable
    public static ModelPipeLine<ResourceLocation, ResourceLocation> resolve(ResourceLocation modelKey) {
        if (router == null) {
            throw new IllegalStateException("LatticePipeLineRouter is not initialized yet (registerDefaultRoutes)");
        }
        return router.resolve(modelKey);
    }
}
