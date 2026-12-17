package test.lattice.modelling.testkit;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Test-only host for the JE model reload regression: mounts an {@link McModelHandle} for a JE
 * {@code .json} model through the real production pipeline, destroys it on every resource reload
 * and re-mounts it on the client tick (the same lifecycle KuaYue's OverheadModelRenderer uses).
 * Game objects are touched only on client tick/render threads; tests read volatile results.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class JeReloadHarness {
    public static final ResourceLocation MODEL = ResourceLocation.parse("lattice_reload_test:models/je/reload_cube.json");
    public static final ResourceLocation TEXTURE = ResourceLocation.parse("lattice_reload_test:je/reload_uv");
    public static final ResourceLocation INSTANCE = ResourceLocation.parse("lattice_reload_test:reload_instance");
    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile boolean active;
    private static volatile boolean remountRequested;
    private static volatile boolean reloadListenerCalls;
    private static volatile Throwable failure;
    private static volatile String failureSource = "";
    private static volatile boolean mounted;
    private static volatile boolean spriteIsReal;
    private static volatile String spriteName = "<unprobed>";
    private static volatile boolean modelPresent;
    private static volatile boolean modelReplaced;
    private static volatile int mountCount;
    private static volatile int remountGeneration;
    private static volatile int renderedFrames;
    private static Model modelAtStart;
    private static McModelHandle handle;
    private static ModelInstance boundInstance;

    private JeReloadHarness() {}

    // ---- runner-thread controls / reads (volatile only; no game objects) ----

    public static void start() {
        active = true;
        remountRequested = false;
        reloadListenerCalls = false;
        failure = null;
        failureSource = "";
        mounted = false;
        spriteIsReal = false;
        spriteName = "<unprobed>";
        modelPresent = false;
        modelReplaced = false;
        mountCount = 0;
        remountGeneration = 0;
        renderedFrames = 0;
        modelAtStart = null;
    }

    public static void stop() {
        active = false;
        remountRequested = false;
    }

    /** Asks the client tick to destroy and freshly mount the handle (post-reload remount). */
    public static void requestRemount() {
        remountRequested = true;
    }

    public static Throwable failure() { return failure; }
    public static boolean mounted() { return mounted; }
    public static boolean spriteIsReal() { return spriteIsReal; }
    public static String spriteName() { return spriteName; }
    public static boolean modelPresent() { return modelPresent; }
    public static boolean modelReplaced() { return modelReplaced; }
    public static int mountCount() { return mountCount; }
    public static int remountGeneration() { return remountGeneration; }
    public static int renderedFrames() { return renderedFrames; }
    public static boolean reloadListenerCalled() { return reloadListenerCalls; }

    public static String failureDescription() {
        return failure == null ? "none" : failureSource + ": " + failure;
    }

    public static Map<String, Object> describe() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("mounted", mounted);
        value.put("mountCount", mountCount);
        value.put("spriteIsReal", spriteIsReal);
        value.put("spriteName", spriteName);
        value.put("modelPresent", modelPresent);
        value.put("modelReplaced", modelReplaced);
        value.put("remountGeneration", remountGeneration);
        value.put("renderedFrames", renderedFrames);
        value.put("failure", failureDescription());
        return value;
    }

    // ---- client events ----

    @SubscribeEvent
    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resourceManager -> {
            if (!active) return;
            reloadListenerCalls = true;
            destroyHandle();
            remountGeneration++;
        });
    }

    @SubscribeEvent
    public static void clientTick(ClientTickEvent.Post event) {
        if (!active) {
            if (handle != null) destroyHandle();
            return;
        }
        if (failure != null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;
        try {
            if (remountRequested) {
                remountRequested = false;
                destroyHandle();
                remountGeneration++;
            }
            if (handle == null) {
                var origin = minecraft.player.getEyePosition().add(minecraft.player.getLookAngle().scale(3.0));
                handle = McModelHandle.of(MODEL, null, INSTANCE, origin);
            }
            if (handle.mount()) {
                mountCount++;
                if (handle.instance() != null && handle.instance() != boundInstance) {
                    boundInstance = handle.instance();
                }
                mounted = true;
            } else {
                mounted = handle.isMounted();
            }
            probeModelAndSprite();
        } catch (Throwable thrown) {
            recordFailure("client_tick", thrown);
        }
    }

    @SubscribeEvent
    public static void renderFrame(RenderFrameEvent.Post event) {
        if (!active || failure != null) return;
        if (handle != null && handle.isMounted() && handle.instance() != null && Minecraft.getInstance().getOverlay() == null) {
            renderedFrames++;
        }
    }

    private static void destroyHandle() {
        if (handle == null) {
            mounted = false;
            boundInstance = null;
            return;
        }
        try {
            handle.destroy();
        } catch (Throwable thrown) {
            recordFailure("destroy", thrown);
        } finally {
            handle = null;
            mounted = false;
            boundInstance = null;
        }
    }

    private static void probeModelAndSprite() {
        Model model = PipelineRegistry.je() == null ? null : PipelineRegistry.je().getModel(MODEL);
        modelPresent = model != null;
        if (model == null) {
            spriteIsReal = false;
            spriteName = "<model-not-published>";
            return;
        }
        if (modelAtStart == null) modelAtStart = model;
        else if (model != modelAtStart) modelReplaced = true;

        TextureAtlasSprite sprite = null;
        Object identifier = null;
        for (Material material : model.getMaterialSet().getMaterials()) {
            for (Texture texture : material.getTextures()) {
                if (texture != null && texture.getData() instanceof MCTextureData data) {
                    identifier = data.getIdentifier();
                    sprite = data.getSprite();
                    break;
                }
            }
            if (sprite != null || identifier != null) break;
        }
        spriteName = sprite == null
                ? "<null:" + identifier + ">"
                : sprite.contents().name().toString();
        // The real atlas sprite carries the source identifier as its contents name; the
        // missing/default sprites never do.
        spriteIsReal = sprite != null && sprite.contents().name().equals(TEXTURE);
    }

    private static void recordFailure(String source, Throwable thrown) {
        if (failure == null) {
            failure = thrown;
            failureSource = source;
            LOGGER.error("JE reload harness failed in {}", source, thrown);
        }
    }
}
