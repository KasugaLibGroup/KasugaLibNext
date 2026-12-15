package cn.kycraft.lattice.rendering.effect.builtin.light;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.EffectRenderPipeline;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Built-in dynamic lights using the shared effect lifecycle and resource-backed post-process graph. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class WorldLights {
    private static EffectRenderPipeline<WorldLight> pipeline;
    private static WorldLightRenderer renderer;
    private static volatile VolumeQuality volumeQuality = new VolumeQuality(48, false);

    /** Half resolution affects scattering only. Surface illumination always uses full resolution. */
    public record VolumeQuality(int steps, boolean halfResolution) {
        public VolumeQuality {
            if (steps < 1 || steps > 128) throw new IllegalArgumentException("Expected 1..128 volume steps");
        }
    }

    public static VolumeQuality volumeQuality() { return volumeQuality; }

    public static void setVolumeQuality(VolumeQuality value) {
        volumeQuality = java.util.Objects.requireNonNull(value);
    }

    private WorldLights() {}

    public static void initialize(RenderPipelineRegistrar registrar) {
        if (pipeline != null && pipeline.isActive()) return;
        renderer = new WorldLightRenderer(registrar);
        pipeline = registrar.effects(RenderPipelineDescriptor.builder(id("collect"), RenderPhase.POST_PROCESS)
                .priority(700).build(), false, renderer);
        renderer.registerGraph(registrar);
    }

    public static EffectHandle<WorldLight> spawn(ClientLevel level, LightSource source) {
        if (pipeline == null || !pipeline.isActive()) throw new IllegalStateException("World light pipeline is not registered");
        return pipeline.spawn(new WorldLight(level, source));
    }

    public static boolean ready() { return renderer != null && renderer.ready(); }
    public static int activeCount() { return pipeline == null ? 0 : pipeline.activeCount(); }
    public static int visibleCount() { return pipeline == null ? 0 : pipeline.lastVisibleCount(); }
    public static void clear() { if (pipeline != null) pipeline.clear(); }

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
