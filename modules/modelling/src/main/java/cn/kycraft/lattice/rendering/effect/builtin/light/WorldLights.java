package cn.kycraft.lattice.rendering.effect.builtin.light;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.EffectRenderPipeline;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.backend.ModelShadowBatch;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.scene.ScenePose;
import net.minecraft.world.phys.AABB;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Built-in dynamic lights using the shared effect lifecycle and resource-backed post-process graph. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class WorldLights {
    /** Supplies moving baked block geometry using the interpolated pose of the current view. */
    @FunctionalInterface
    public interface ShadowProvider {
        /**
         * Supplies posed block meshes for this view's spotlight shadow pass. Test
         * conservative world-space bounds before building an expensive snapshot.
         *
         * @param level client level rendered by this view
         * @param intersects broad-phase overlap test against the selected lights' world-space bounds
         * @param partialTick interpolation fraction for this view
         * @param submit accepts world-space poses and local geometry snapshots during this call;
         *               do not subtract the camera position
         */
        void collect(ClientLevel level, Predicate<AABB> intersects, float partialTick,
                     BiConsumer<ScenePose, MinecraftModelSource.Snapshot> submit);
    }

    static final List<ShadowProvider> SHADOW_PROVIDERS = new CopyOnWriteArrayList<>();

    /** Register a moving-structure adapter. Close the returned handle to detach it. */
    public static AutoCloseable registerShadowProvider(ShadowProvider provider) {
        SHADOW_PROVIDERS.add(java.util.Objects.requireNonNull(provider));
        return () -> SHADOW_PROVIDERS.remove(provider);
    }

    /** Borrowed world-view capture, or null outside active world draws. Never retain across frames. */
    public static ModelShadowBatch shadowBatch() {
        return renderer == null ? null : renderer.shadows.capture();
    }

    private static EffectRenderPipeline<WorldLight> pipeline;
    private static WorldLightRenderer renderer;
    private static volatile VolumeQuality volumeQuality = new VolumeQuality(48, false);

    /**
     * Volumetric quality settings.
     *
     * @param steps primary ray-march steps in [1, 128]
     * @param halfResolution whether volumetric scattering renders at half resolution; surface
     *        illumination always remains full resolution
     */
    public record VolumeQuality(int steps, boolean halfResolution) {
        /**
         * Validates the ray-march step count.
         *
         * @param steps primary ray-march steps in [1, 128]
         * @param halfResolution whether volumetric scattering renders at half resolution
         * @throws IllegalArgumentException if {@code steps} is outside [1, 128]
         */
        public VolumeQuality {
            if (steps < 1 || steps > 128) throw new IllegalArgumentException("Expected 1..128 volume steps");
        }
    }

    /**
     * Returns the current volumetric quality settings.
     *
     * @return the settings used by the world-light renderer
     */
    public static VolumeQuality volumeQuality() { return volumeQuality; }

    /**
     * Replaces the volumetric quality settings used by subsequent frames.
     *
     * @param value new quality settings
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static void setVolumeQuality(VolumeQuality value) {
        volumeQuality = java.util.Objects.requireNonNull(value);
    }

    private WorldLights() {}

    /**
     * Installs the world-light effect pipeline and its post-process graph.
     *
     * <p>Calling this while the pipeline is already active has no effect.</p>
     *
     * @param registrar registrar that owns the render pipeline and graph
     */
    public static void initialize(RenderPipelineRegistrar registrar) {
        if (pipeline != null && pipeline.isActive()) return;
        renderer = new WorldLightRenderer(registrar);
        pipeline = registrar.effects(RenderPipelineDescriptor.builder(id("collect"), RenderPhase.POST_PROCESS)
                .priority(700).build(), false, renderer);
        renderer.registerGraph(registrar);
    }

    /**
     * Spawns a light owned by the supplied client level's world-light pipeline.
     *
     * @param level client level whose lifetime bounds the light
     * @param source immutable light settings in world coordinates
     * @return a handle that can be used to inspect or remove the light
     * @throws IllegalStateException if the pipeline has not been initialized
     * @throws NullPointerException if {@code level} or {@code source} is {@code null}
     */
    public static EffectHandle<WorldLight> spawn(ClientLevel level, LightSource source) {
        if (pipeline == null || !pipeline.isActive()) throw new IllegalStateException("World light pipeline is not registered");
        return pipeline.spawn(new WorldLight(level, source));
    }

    /**
     * Returns whether the world-light renderer has finished preparing its resources.
     *
     * @return {@code true} after renderer resources are ready
     */
    public static boolean ready() { return renderer != null && renderer.ready(); }
    /**
     * Returns the number of active light effects.
     *
     * @return active light count, or zero before initialization
     */
    public static int activeCount() { return pipeline == null ? 0 : pipeline.activeCount(); }
    /**
     * Returns the visible light count reported for the most recently rendered frame.
     *
     * @return visible light count, or zero before initialization
     */
    public static int visibleCount() { return pipeline == null ? 0 : pipeline.lastVisibleCount(); }
    /** Removes every active world light from the pipeline. */
    /**
     * Clears all active effects in the world-light pipeline; does nothing before initialization.
     */
    public static void clear() { if (pipeline != null) pipeline.clear(); }

    /**
     * Clears active lights and releases renderer resources when the client disconnects.
     *
     * @param event client logout event
     */
    @SubscribeEvent
    public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        if (renderer == null) return;
        WorldLightRenderer retired = renderer;
        if (RenderSystem.isOnRenderThread()) retired.release();
        else RenderSystem.recordRenderCall(retired::release);
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "lighting/" + path);
    }
}
