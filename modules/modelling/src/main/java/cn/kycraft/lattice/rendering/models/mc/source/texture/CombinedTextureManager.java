package cn.kycraft.lattice.rendering.models.mc.source.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.client.loading.LoadingIndicator;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.models.mc.source.texture.bake.PbrBakeCoordinator;
import cn.kycraft.lattice.rendering.models.mc.source.texture.bake.PbrBakeProfile;
import cn.kycraft.lattice.rendering.models.mc.source.texture.bake.PbrBakeResult;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.structure.Pair;
import lombok.NonNull;
import net.minecraft.Util;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

public class CombinedTextureManager extends LatticeTextureManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    protected final TextureAtlas normalMap;
    protected final TextureAtlas specularMap;
    private final Map<Object, SpriteUploader<?>[]> spriteUploaders;
    private final Map<Object, SpriteContents[]> caches;
    /** Immutable lookup replaced in one write after each successful atlas upload. */
    private volatile Map<Object, TextureAtlasSprite[]> loadedSprites;
    private final Set<Object> warnedMissing = ConcurrentHashMap.newKeySet();
    private final Map<Object, BakeRequest> bakeRequests;
    private final Function<ResourceLocation, SpriteContents>[] missingImages;
    private final DefaultSpriteSupplier[] defaultSprites;

    public interface DefaultSpriteSupplier {
        SpriteContents get(ResourceLocation rl, int width, int height);
    }

    public CombinedTextureManager(SourceType type, String name,
                                  TextureManager textureManager,
                                  ResourceLocation textureAtlasLocation,
                                  @Nullable Function<ResourceLocation, SpriteContents> missingImage,
                                  ResourceLocation normalMapLocation,
                                  @Nullable Function<ResourceLocation, SpriteContents> missingNormalMapImage,
                                  @NonNull DefaultSpriteSupplier defaultNormalSprite,
                                  ResourceLocation specularMapLocation,
                                  @Nullable Function<ResourceLocation, SpriteContents> missingSpecularMapImage,
                                  @NonNull DefaultSpriteSupplier defaultSpecularSprite) {
        super(type, name, textureManager, textureAtlasLocation, missingImage);
        this.normalMap = new TextureAtlas(normalMapLocation);
        this.specularMap = new TextureAtlas(specularMapLocation);
        this.spriteUploaders = new ConcurrentHashMap<>();
        this.caches = new ConcurrentHashMap<>();
        this.loadedSprites = Map.of();
        this.bakeRequests = new ConcurrentHashMap<>();
        this.missingImages = new Function[]{missingImage, missingNormalMapImage, missingSpecularMapImage};
        this.defaultSprites = new DefaultSpriteSupplier[]{defaultNormalSprite, defaultSpecularSprite};
        textureManager.register(this.normalMap.location(), this.normalMap);
        textureManager.register(this.specularMap.location(), this.specularMap);
    }

    @Override
    public @NotNull CompletableFuture<Void> reload(PreparationBarrier preparationBarrier, @NotNull ResourceManager resourceManager, @NotNull ProfilerFiller preparationsProfiler, @NotNull ProfilerFiller reloadProfiler, @NotNull Executor backgroundExecutor, @NotNull Executor gameExecutor) {
        SpriteLoader[] loaders = new SpriteLoader[]{
                SpriteLoader.create(this.textureAtlas),
                SpriteLoader.create(this.normalMap),
                SpriteLoader.create(this.specularMap)
        };
        CompletableFuture<SpriteLoader.Preparations[]> preparations = preparePbrBakes(backgroundExecutor, gameExecutor)
                .thenCompose(ignored -> combinedLoadAndStitch(loaders, 0, backgroundExecutor));
        return preparations.thenCompose(param -> {
            List<CompletableFuture<SpriteLoader.Preparations>> l = new ArrayList<>(3);
            for (SpriteLoader.Preparations p : param) {
                l.add(p.waitForUpload());
            }
            return Util.sequence(l);
        }).thenCompose(preparationBarrier::wait)
                .thenAcceptAsync(param -> {
                    this.apply(param, reloadProfiler);
                    publishLoadedSprites();
                    caches.clear();
                    spriteUploaders.clear();
                    bakeRequests.clear();
                    PbrBakeCoordinator.getInstance().releaseMemoryResults();
                }, gameExecutor);
    }

    /**
     * Builds the complete next lookup from this generation's uploaded atlases and swaps it in
     * with a single volatile write. Every identifier registered this round that did not yield
     * sprite content maps to the current atlas missing sprite instead of disappearing.
     */
    private void publishLoadedSprites() {
        TextureAtlasSprite[] missing = currentMissingSprites();
        Map<Object, SpriteContents[]> ready = new HashMap<>(caches);
        Set<Object> registered = new HashSet<>(spriteUploaders.keySet());
        Map<Object, TextureAtlasSprite[]> resolved = new HashMap<>();
        if (missing != null) resolved.put(MissingTextureAtlasSprite.getLocation(), missing);
        ready.forEach((identifier, contents) -> {
            TextureAtlasSprite[] sprites = new TextureAtlasSprite[contents.length];
            for (int i = 0; i < contents.length; i++) {
                SpriteContents content = contents[i];
                TextureAtlas atlas = getAtlas(i);
                sprites[i] = atlas.getTextures().get(content.name());
                if (sprites[i] == null) {
                    LOGGER.warn("Combined texture atlas {} has no sprite for content {}",
                            atlas.location(), content.name());
                    sprites[i] = missing != null && i < missing.length ? missing[i] : null;
                }
            }
            resolved.put(identifier, sprites);
        });
        Map<Object, TextureAtlasSprite[]> next = withMissingFallback(resolved, registered, missing, identifier -> {
            if (warnedMissing.add(identifier)) {
                LOGGER.warn("Combined texture atlas {} has no sprite content for registered identifier {}; using the current missing sprite",
                        textureAtlas.location(), identifier);
            }
        });
        warnedMissing.removeIf(identifier -> !registered.contains(identifier));
        loadedSprites = Map.copyOf(next);
    }

    /** Adds the current missing entry for every registered identifier that resolved no sprite. */
    static <K, V> Map<K, V> withMissingFallback(Map<K, V> resolved, Set<K> registered, V missing,
                                               java.util.function.Consumer<K> onMissing) {
        Map<K, V> next = new HashMap<>(resolved);
        if (missing == null) return next;
        for (K identifier : registered) {
            if (next.containsKey(identifier)) continue;
            next.put(identifier, missing);
            if (onMissing != null) onMissing.accept(identifier);
        }
        return next;
    }

    /** Current Lattice atlas missing sprites (texture, normal, specular), or null before first upload. */
    private TextureAtlasSprite[] currentMissingSprites() {
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[3];
        boolean any = false;
        for (int i = 0; i < 3; i++) {
            sprites[i] = getAtlas(i).getTextures().get(MissingTextureAtlasSprite.getLocation());
            any |= sprites[i] != null;
        }
        return any ? sprites : null;
    }

    @Override
    @Deprecated
    protected CompletableFuture<SpriteLoader.Preparations> loadAndStitch(SpriteLoader loader, int mipLevel, Executor executor) {
        throw new UnsupportedOperationException("Use combinedLoadAndStitch instead for combined texture manager");
    }

    protected CompletableFuture<SpriteLoader.Preparations[]> combinedLoadAndStitch(SpriteLoader[] loaders, int mipLevel, Executor executor) {
        return CompletableFuture.supplyAsync(this::combinedList, executor)
                .thenCompose(list -> runCombinedSuppliers(list, executor))
                .thenApply(param -> {
                    List<SpriteContents> textures = new ArrayList<>();
                    List<SpriteContents> normalMaps = new ArrayList<>();
                    List<SpriteContents> mrMaps = new ArrayList<>();
                    for (SpriteContents[] contents : param) {
                        textures.add(contents[0]);
                        normalMaps.add(contents[1]);
                        mrMaps.add(contents[2]);
                    }
                    SpriteLoader.Preparations[] preparations = new SpriteLoader.Preparations[3];
                    preparations[0] = loaders[0].stitch(textures, mipLevel, executor);
                    preparations[1] = loaders[1].stitch(normalMaps, mipLevel, executor);
                    preparations[2] = loaders[2].stitch(mrMaps, mipLevel, executor);
                    return preparations;
                });
    }

    @Override
    @Deprecated
    protected List<Supplier<Pair<Object, SpriteContents>>> list() {
        throw new UnsupportedOperationException("Use combinedList instead for combined texture manager");
    }

    protected List<Supplier<Pair<Object, SpriteContents[]>>> combinedList() {
        ResourceLocation missingNo = MissingTextureAtlasSprite.getLocation();
        List<Supplier<Pair<Object, SpriteContents[]>>> combined = new ArrayList<>();
        combined.add(() -> Pair.of(missingNo, new SpriteContents[]{
                missingImages[0] != null ? missingImages[0].apply(missingNo) : MissingTextureAtlasSprite.create(),
                missingImages[1] != null ? missingImages[1].apply(missingNo) : MissingTextureAtlasSprite.create(),
                missingImages[2] != null ? missingImages[2].apply(missingNo) : MissingTextureAtlasSprite.create()
        }));
        combined.add(() -> Pair.of(RenderState.DEFAULT_TRANSPARENCY, new SpriteContents[] {
                RenderState.createTransparencyDefaultSprite(),
                RenderState.createTransparencyDefaultSprite(),
                RenderState.createTransparencyDefaultSprite()
        }));
        for (SpriteUploader<?>[] uploader : spriteUploaders.values()) {
            combined.add(() -> {
                Object identifier = uploader[0].getResourceIdentifier();
                Objects.requireNonNull(uploader[0]);
                SpriteContents content = uploader[0].loadSprite(null, null);
                if (content == null) return Pair.of(identifier, null);
                int width = content.width(), height = content.height();
                @Nullable SpriteContents normalContent = null, specularContent = null;
                BakeRequest bakeRequest = bakeRequests.get(identifier);
                PbrBakeResult baked = bakeRequest == null ? null : PbrBakeCoordinator.getInstance().getOrBake(
                        bakeRequest.source(), bakeRequest.profile()
                );
                if (baked != null) {
                    try {
                        normalContent = SpriteUploader.fromImage(content.name(), baked.normalMap());
                        specularContent = SpriteUploader.fromImage(content.name(), baked.specularMap());
                    } catch (RuntimeException exception) {
                        LOGGER.warn("Failed to decode baked PBR maps for {}; using defaults", identifier, exception);
                        normalContent = defaultSprites[0].get(content.name(), width, height);
                        specularContent = defaultSprites[1].get(content.name(), width, height);
                    }
                } else if (uploader[1] == null) {
                    normalContent = defaultSprites[0].get(content.name(), width, height);
                } else {
                    normalContent = uploader[1].loadSprite(null, null);
                    if (normalContent == null) {
                        normalContent = defaultSprites[0].get(content.name(), width, height);
                    }
                }
                if (baked != null) {
                    // Both maps were assigned together above.
                } else if (uploader[2] == null) {
                    specularContent = defaultSprites[1].get(content.name(), width, height);
                } else {
                    specularContent = uploader[2].loadSprite(null, null);
                    if (specularContent == null) {
                        specularContent = defaultSprites[1].get(content.name(), width, height);
                    }
                }
                Objects.requireNonNull(normalContent);
                Objects.requireNonNull(specularContent);
                if (content.width() != normalContent.width() || content.height() != normalContent.height()) {
                    throw new IllegalStateException("Texture and normal map dimensions do not match for " + identifier);
                }

                if (content.width() != specularContent.width() || content.height() != specularContent.height()) {
                    throw new IllegalStateException("Texture and metallic-roughness map dimensions do not match for " + identifier);
                }
                return Pair.of(identifier, new SpriteContents[]{content, normalContent, specularContent});
            });
        }
        return combined;
    }

    public void requestPbrBake(Object identifier, BufferedImage source, PbrBakeProfile profile) {
        bakeRequests.compute(identifier, (ignored, request) -> {
            if (request == null) return new BakeRequest(identifier, source, profile);
            if (request.source() != source || !request.profile().equals(profile)) {
                throw new IllegalStateException(
                        "A texture identifier cannot use multiple PBR sources or profiles: " + identifier
                );
            }
            return request;
        });
    }

    private CompletableFuture<Void> preparePbrBakes(Executor backgroundExecutor, Executor gameExecutor) {
        if (bakeRequests.isEmpty()) return CompletableFuture.completedFuture(null);
        List<BakeRequest> requests = List.copyOf(bakeRequests.values());
        long batchStart = System.nanoTime();
        PbrBakeCoordinator coordinator = PbrBakeCoordinator.getInstance();
        PbrBakeCoordinator.PbrBakeStats before = coordinator.stats();
        LoadingIndicator.label("Loading " + requests.size() + " PBR cache entries");
        List<CompletableFuture<BakeRequest>> cacheChecks = requests.stream()
                .map(request -> CompletableFuture.supplyAsync(
                        () -> coordinator.loadFromCache(request.source(), request.profile()) ? null : request,
                        backgroundExecutor
                ))
                .toList();
        Set<BufferedImage> uniqueSources = Collections.newSetFromMap(new IdentityHashMap<>());
        long variantPixels = 0L;
        for (BakeRequest request : requests) {
            uniqueSources.add(request.source());
            variantPixels += (long) request.source().getWidth() * request.source().getHeight();
        }
        long finalVariantPixels = variantPixels;
        CompletableFuture<?>[] checks = cacheChecks.toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(checks).thenCompose(ignored -> {
            List<BakeRequest> misses = cacheChecks.stream()
                    .map(CompletableFuture::join)
                    .filter(Objects::nonNull)
                    .toList();
            if (misses.isEmpty()) {
                LoadingIndicator.label("Stitching cached PBR atlases");
                return CompletableFuture.completedFuture(null);
            }

            LoadingIndicator.label("GPU baking " + misses.size() + " PBR textures");
            boolean trace = Boolean.getBoolean("lattice.pbr.traceGpuBake");
            CompletableFuture<Void> batch = CompletableFuture.completedFuture(null);
            for (int i = 0; i < misses.size(); i++) {
                BakeRequest request = misses.get(i);
                int index = i + 1;
                batch = batch.thenCompose(previous -> {
                    if (trace) LOGGER.info("[pbr-gpu-trace] begin {}/{} identifier={} size={}x{} profile={}",
                            index, misses.size(), traceIdentifier(request.identifier()),
                            request.source().getWidth(), request.source().getHeight(),
                            request.profile().cacheDescriptor());
                    return coordinator.bakeMissing(request.source(), request.profile(), backgroundExecutor, gameExecutor);
                });
                if (trace) batch = batch.thenRun(() -> LOGGER.info("[pbr-gpu-trace] complete {}/{} identifier={}",
                        index, misses.size(), traceIdentifier(request.identifier())));
            }
            return batch;
        }).thenRun(() -> {
            PbrBakeCoordinator.PbrBakeStats after = coordinator.stats();
            long elapsedNanos = System.nanoTime() - batchStart;
            LOGGER.info("Prepared {} stylized PBR variants from {} source textures ({}, {}): "
                            + "GPU {}, CPU {}, disk hits {}, failures {}, elapsed {}",
                    requests.size(), uniqueSources.size(), formatPixels(finalVariantPixels),
                    requests.size() - uniqueSources.size() + " shared-source variants",
                    after.gpuBakes() - before.gpuBakes(),
                    after.cpuBakes() - before.cpuBakes(),
                    after.cacheHits() - before.cacheHits(),
                    after.failures() - before.failures(), formatMillis(elapsedNanos));
        });
    }

    private static String formatPixels(long pixels) {
        return String.format(Locale.ROOT, "%.1f MP", pixels / 1_000_000.0);
    }

    private static String formatMillis(long nanos) {
        return String.format(Locale.ROOT, "%.1f ms", nanos / 1_000_000.0);
    }

    private static Object traceIdentifier(Object identifier) {
        if (identifier instanceof Pair<?, ?> pair) return pair.getFirst();
        return identifier;
    }

    private record BakeRequest(Object identifier, BufferedImage source, PbrBakeProfile profile) {}

    @Override
    @Deprecated
    public CompletableFuture<List<SpriteContents>> runSpriteSuppliers(List<Supplier<Pair<Object, SpriteContents>>> factories, Executor executor) {
        throw new UnsupportedOperationException("Use runCombinedSuppliers instead for combined texture manager");
    }

    public CompletableFuture<List<SpriteContents[]>> runCombinedSuppliers(List<Supplier<Pair<Object, SpriteContents[]>>> factories, Executor executor) {
        List<CompletableFuture<SpriteContents[]>> list = factories.stream().map(
                element -> CompletableFuture.supplyAsync(
                        () -> {
                            Pair<Object, SpriteContents[]> pair = element.get();
                            Object identifier = pair.getFirst();
                            SpriteContents[] contents = pair.getSecond();
                            if (contents != null) caches.put(identifier, contents);
                            return contents;
                        }, executor
                )
        ).toList();
        return Util.sequence(list).thenApply(param -> param.stream().filter(Objects::nonNull).toList());
    }

    protected void apply(List<SpriteLoader.Preparations> preparations, ProfilerFiller profiler) {
        profiler.startTick();
        profiler.push("upload");
        for (int i = 0; i < 3; i++) {this.getAtlas(i).upload(preparations.get(i));}
        profiler.pop();
        profiler.endTick();
    }

    @Override
    @Deprecated
    protected void apply(SpriteLoader.Preparations preparations, ProfilerFiller profiler) {
        throw new UnsupportedOperationException("Use apply(List<SpriteLoader.Preparations>) instead for combined texture manager");
    }

    @Override
    public Optional<InputStream> load(@NonNull Object sourceIdentifier) {
        return this.load(sourceIdentifier, null, null);
    }


    public Optional<InputStream> load(@NonNull Object sourceIdentifier,
                                      @Nullable Object normalMapIdentifier,
                                      @Nullable Object specularMapIdentifier) {
        if (this.spriteUploaders.containsKey(sourceIdentifier)) {
            return Optional.empty();
        }
        for (Source<?, ?> source : getSources().values()) {
            if (source.isValidInput(sourceIdentifier)) {
                this.spriteUploaders.put(sourceIdentifier, new SpriteUploader[]{
                        new SpriteUploader(this, (TextureSource) source, sourceIdentifier),
                        normalMapIdentifier != null ? new SpriteUploader<>(this,(TextureSource) source, normalMapIdentifier) : null,
                        specularMapIdentifier != null ? new SpriteUploader<>(this,(TextureSource) source, specularMapIdentifier) : null
                });
                return Optional.empty();
            }
        }
        throw new IllegalArgumentException("No source found for identifier: " + sourceIdentifier);
    }

    @Override
    public TextureAtlasSprite get(Object identifier) {
        TextureAtlasSprite[] sprites = loadedSprites.get(identifier);
        if (sprites != null) return sprites[0];
        // After the first upload the atlas is initialized: unknown/unregistered IDs still get
        // the current atlas missing sprite rather than a null that would NPE in backend UV setup.
        TextureAtlasSprite missing = getAtlas(0).getTextures().get(MissingTextureAtlasSprite.getLocation());
        if (missing == null) return null;
        if (warnedMissing.add(identifier)) {
            LOGGER.warn("Combined texture atlas {} has no entry for identifier {}; using the current missing sprite",
                    textureAtlas.location(), identifier);
        }
        return missing;
    }

    @Override
    public @NonNull TextureAtlas getTextureAtlas() {
        return super.getTextureAtlas();
    }

    public @NonNull TextureAtlas getNormalMap() {
        return normalMap;
    }

    public @NonNull TextureAtlas getSpecularMap() {
        return specularMap;
    }

    public @NonNull TextureAtlas getAtlas(int index) {
        return switch (index) {
            case 0 -> getTextureAtlas();
            case 1 -> getNormalMap();
            case 2 -> getSpecularMap();
            default -> throw new IllegalArgumentException("Invalid atlas index: " + index);
        };
    }

    public void dumpAllContents(Path destDir) {
        if (!destDir.toFile().exists()) {
            destDir.toFile().mkdirs();
        }
        for (int i = 0; i < 3; i++) {
            TextureAtlas atlas = getAtlas(i);
            String suffix = switch (i) {
                case 0 -> "texture";
                case 1 -> "normal";
                case 2 -> "specular";
                default -> throw new IllegalArgumentException("Invalid atlas index: " + i);
            };
            Path path = destDir.resolve(suffix);
            if (!path.toFile().exists()) {
                path.toFile().mkdirs();
            }
            try {
                atlas.dumpContents(ResourceLocation.tryParse("texture"), path);
            } catch (Exception e) {
                System.err.println("Failed to dump " + suffix + " atlas: " + e.getMessage());
            }
        }
    }
}
