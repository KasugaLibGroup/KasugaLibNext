package cn.kycraft.lattice.rendering.models.mc.source.model;

import cn.kycraft.lattice.client.loading.LoadingIndicator;
import cn.kycraft.lattice.rendering.models.mc.api.McJavaEntityModels;
import cn.kycraft.lattice.rendering.models.mc.api.pbr.PbrUserConfig;
import cn.kycraft.lattice.rendering.models.mc.source.texture.LatticeTextureManager;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPublicationBatch;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.mc.source.model.assembly.AssemblyResourceDefinitions;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssemblyDefinition;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import lombok.NonNull;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class LatticeModelManager implements PreparableReloadListener, AutoCloseable {

    private final Collection<LatticeTextureManager> textureManagers;
    private final Collection<Object> inputIdentifiers;

    private ModelScanner modelScanner;
    private PipeLineRouter pipeLineRouter;
    private final ModelPublicationBatch<ResourceLocation> publications = new ModelPublicationBatch<>();
    private LatticeTextureManager javaEntityTextures;

    public LatticeModelManager(Collection<LatticeTextureManager> textureManagers) {
        this.textureManagers = textureManagers;
        this.inputIdentifiers = new ArrayList<>();

        this.modelScanner = new LatticeModelScanner();
        this.pipeLineRouter = new LatticePipeLineRouter();
    }

    public LatticeModelManager(SourceType type,
                              String name,
                              Collection<LatticeTextureManager> textureManagers,
                              ModelScanner modelScanner,
                              PipeLineRouter pipeLineRouter) {
        this.inputIdentifiers = new ArrayList<>();
        this.textureManagers = textureManagers;
        this.modelScanner = modelScanner;
        this.pipeLineRouter = pipeLineRouter;
    }

    public void registerModel(Object inputIdentifier) {
        this.inputIdentifiers.add(inputIdentifier);
    }

    public void registerRouter(PipeLineRouter router) {
        this.pipeLineRouter = router;
    }

    public void registerModelScanner(ModelScanner modelScanner) {
        this.modelScanner = modelScanner;
    }

    public void registerJavaEntityModels(LatticeTextureManager textures) {
        this.javaEntityTextures = textures;
    }

    /** A loader may return a cached dependency alongside multiple roots; distinct models still conflict. */
    static <K> void mergePrepared(Map<K, Model> target, Map<K, Model> loaded, Object source) {
        loaded.forEach((key, model) -> {
            var previous = target.putIfAbsent(key, model);
            if (previous != null && previous != model) {
                throw new IllegalStateException("Duplicate model key " + key + " from " + source);
            }
        });
    }

    @Override
    public void close() {
        publications.close();
    }

    @Override
    public CompletableFuture<Void> reload(PreparationBarrier barrier,
                                          @NonNull ResourceManager resourceManager,
                                          @NonNull ProfilerFiller preparationProfiler,
                                          @NonNull ProfilerFiller reloadProfiler,
                                          @NonNull Executor backgroundExecutor,
                                          @NonNull Executor gameExecutor) {
        ModelResourceReadiness.beginReload(this);
        Map<ModelPipeLine<ResourceLocation, ResourceLocation>, Map<ResourceLocation, Model>> preparedModels =
                new IdentityHashMap<>();
        Map<ResourceLocation, ModelAssemblyDefinition<McModelAssemblies.Reference>> preparedAssemblies = new HashMap<>();
        ModelPipeLine<ResourceLocation, ResourceLocation> javaEntityPipeline = PipelineRegistry.get(PipelineRegistry.JAVA_ENTITY);
        CompletableFuture<McJavaEntityModels.Prepared> future;
        try {
            future = CompletableFuture.supplyAsync(() -> {
            LoadingIndicator.begin("Scanning model resources", 1);
            PbrUserConfig.reload(Minecraft.getInstance().gameDirectory.toPath().resolve("config"));

            modelScanner.setConfig(ModelProxyConfigLoader.loadConfig(resourceManager));
            List<ResourceLocation> scanned = modelScanner.scan(resourceManager);
            preparedAssemblies.putAll(AssemblyResourceDefinitions.load(resourceManager));

            Map<ModelPipeLine<ResourceLocation, ResourceLocation>, List<ResourceLocation>> routed =
                    new IdentityHashMap<>(pipeLineRouter.route(scanned));
            if (javaEntityPipeline != null) {
                // Java entity IDs are virtual, even if a pack contains files with the same suffix.
                routed.remove(javaEntityPipeline);
            }
            int modelCount = routed.values().stream().mapToInt(List::size).sum();
            int totalSteps = modelCount + 2;
            int completed = 1;

            // One resource generation starts per reload: invalidate each pipeline's loader once,
            // before any root is prepared. Identity dedupe keeps a pipeline that appears twice
            // (registered snapshot plus custom route) from resetting mid-batch.
            Set<ModelPipeLine<ResourceLocation, ResourceLocation>> stalePipelines =
                    Collections.newSetFromMap(new IdentityHashMap<>());
            if (PipelineRegistry.isInitialized()) stalePipelines.addAll(PipelineRegistry.pipelines());
            stalePipelines.addAll(routed.keySet());
            stalePipelines.remove(javaEntityPipeline);
            for (ModelPipeLine<ResourceLocation, ResourceLocation> pipeline : stalePipelines) {
                pipeline.beginResourceReload();
            }

            for(Map.Entry<ModelPipeLine<ResourceLocation, ResourceLocation>, List<ResourceLocation>> entry : routed.entrySet()) {
                for(ResourceLocation location : entry.getValue()) {
                    LoadingIndicator.update("Loading model " + location, completed, totalSteps);
                    Map<ResourceLocation, Model> loaded = entry.getKey().prepareModel(location, null);
                    Map<ResourceLocation, Model> target =
                            preparedModels.computeIfAbsent(entry.getKey(), ignored -> new HashMap<>());
                    mergePrepared(target, loaded, location);
                    completed++;
                    LoadingIndicator.update("Loaded model " + location, completed, totalSteps);
                }
            }
            LoadingIndicator.update("Preparing PBR textures and atlases", totalSteps - 1, totalSteps);
            return javaEntityPipeline != null && javaEntityTextures != null
                    ? McJavaEntityModels.prepare(resourceManager, javaEntityTextures) : null;
            }, backgroundExecutor);
        } catch (RuntimeException | Error failure) {
            LoadingIndicator.complete();
            ModelResourceReadiness.completeReload(this, false);
            throw failure;
        }
        CompletableFuture<McJavaEntityModels.Prepared> allTexturesFuture = future.thenCompose(javaEntities -> {
            List<CompletableFuture<Void>> textureFutures = textureManagers.stream()
                    .map(manager -> manager.reload(barrier, resourceManager, preparationProfiler, reloadProfiler, backgroundExecutor, gameExecutor))
                    .toList();
            return CompletableFuture.allOf(textureFutures.toArray(CompletableFuture[]::new))
                    .thenApply(ignored -> javaEntities);
        });
        return allTexturesFuture.thenAcceptAsync(javaEntities -> {
            // The texture reload passes the apply barrier after vanilla's EntityModelSet reload.
            if (javaEntities != null) {
                preparedModels.put(javaEntityPipeline, javaEntities.bake(Minecraft.getInstance().getEntityModels()));
            }
            LoadingIndicator.label("Publishing models");
            var assemblies = PipelineRegistry.assemblies();
            if (assemblies != null) {
                assemblies.publishResourceGeneration(preparedAssemblies, publications, preparedModels);
            } else publications.publish(preparedModels);
        }, gameExecutor).whenComplete((ignored, throwable) -> {
            LoadingIndicator.complete();
            ModelResourceReadiness.completeReload(this, throwable == null);
        });
    }

}
