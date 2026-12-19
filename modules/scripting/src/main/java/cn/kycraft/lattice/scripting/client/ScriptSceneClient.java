package cn.kycraft.lattice.scripting.client;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.scripting.ScriptScenePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class ScriptSceneClient {
    private static final Gson GSON = new Gson();
    private static final ArrayList<EffectHandle<WorldLight>> LIGHTS = new ArrayList<>();
    private static final Map<String, ScriptSceneWindow> WINDOWS = new HashMap<>();
    private static ClientLevel level;
    private static int remaining;
    private static String json = "";
    private static Scene scene;

    private ScriptSceneClient() {}

    public static void receive(ScriptScenePayload payload) {
        ClientLevel current = Minecraft.getInstance().level;
        if (current == null || !current.dimension().location().equals(payload.dimension())) return;
        if (current != level) clear();
        if (payload.json().isEmpty()) {
            clear();
            return;
        }
        level = current;
        remaining = 60;
        if (json.equals(payload.json()) && LIGHTS.stream().allMatch(EffectHandle::isActive)) return;
        json = payload.json();
        try {
            Scene next = GSON.fromJson(json, Scene.class);
            if (scene == null || !Arrays.equals(scene.lights(), next.lights()) || LIGHTS.stream().anyMatch(light -> !light.isActive())) {
                for (EffectHandle<WorldLight> light : LIGHTS) light.remove();
                LIGHTS.clear();
                for (Light light : next.lights()) LIGHTS.add(WorldLights.spawn(current, light.source()));
            }
            Map<String, ScriptSceneWindow.Definition> definitions = new HashMap<>();
            for (ScriptSceneWindow.Definition window : next.windows()) definitions.put(window.id(), window);
            WINDOWS.entrySet().removeIf(entry -> {
                if (definitions.containsKey(entry.getKey())) return false;
                entry.getValue().close();
                return true;
            });
            for (ScriptSceneWindow.Definition window : definitions.values()) {
                WINDOWS.computeIfAbsent(window.id(), ScriptSceneWindow::new).update(window, definitions.get(window.linked()));
            }
            scene = next;
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("Invalid script scene", error);
            clear();
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (level != null && (Minecraft.getInstance().level != level || --remaining <= 0)) clear();
    }

    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    private static void clear() {
        for (EffectHandle<WorldLight> light : LIGHTS) light.remove();
        for (ScriptSceneWindow window : WINDOWS.values()) window.close();
        LIGHTS.clear();
        WINDOWS.clear();
        scene = null;
        level = null;
        json = "";
    }

    @SubscribeEvent
    public static void renderWorld(RenderLevelStageEvent event) {
        if (scene == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        for (ScriptSceneWindow window : WINDOWS.values()) window.render(event);
    }

    @SubscribeEvent
    public static void crosshair(RenderGuiLayerEvent.Pre event) {
        if (scene != null && scene.hud() != null && scene.hud().hideCrosshair()
                && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void renderHud(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (scene == null || scene.hud() == null || minecraft.options.hideGui) return;
        GuiGraphics graphics = event.getGuiGraphics();
        Hud hud = scene.hud();
        for (Rectangle rect : hud.rectangles()) {
            int x = graphics.guiWidth() / 2 + rect.x();
            int y = anchorY(graphics, rect.anchor()) + rect.y();
            graphics.fill(x, y, x + rect.width(), y + rect.height(), rect.color());
        }
        for (Label label : hud.labels()) {
            graphics.drawCenteredString(minecraft.font, label.text(), graphics.guiWidth() / 2 + label.x(),
                    anchorY(graphics, label.anchor()) + label.y(), label.color());
        }
    }

    private static int anchorY(GuiGraphics graphics, String anchor) {
        return switch (anchor) {
            case "top" -> 0;
            case "bottom" -> graphics.guiHeight();
            default -> graphics.guiHeight() / 2;
        };
    }

    private record Scene(Light[] lights, ScriptSceneWindow.Definition[] windows, Hud hud) {
        Scene {
            lights = lights == null ? new Light[0] : lights;
            windows = windows == null ? new ScriptSceneWindow.Definition[0] : windows;
            if (lights.length > 32 || windows.length > 4) throw new IllegalArgumentException("Too many scene objects");
        }
    }

    private record Light(String type, double[] position, float range, Float kelvin, float intensity, float density,
                         float width, float height, float yaw, float pitch, Float innerAngle, Float outerAngle,
                         Boolean shadows, Float baseRadius, Boolean surfaceLighting) {
        LightSource source() {
            double x = position[0], y = position[1], z = position[2];
            LightSource.Builder builder = switch (Objects.requireNonNullElse(type, "volumetric")) {
                case "point" -> LightSource.point(x, y, z);
                case "area" -> LightSource.area(x, y, z, width, height).rotation(yaw, pitch);
                case "volumetric" -> LightSource.volumetric(x, y, z).medium(density, 0.15f);
                case "spot" -> LightSource.spot(x, y, z).rotation(yaw, pitch).medium(density, 0.15f)
                        .shadows(shadows == null || shadows)
                        .cone(innerAngle == null ? 15 : innerAngle, outerAngle == null ? 25 : outerAngle)
                        .baseRadius(baseRadius == null ? 0 : baseRadius);
                default -> throw new IllegalArgumentException("Unknown light type: " + type);
            };
            if (kelvin != null) builder.temperature(kelvin);
            return builder.range(range).intensity(intensity)
                    .surfaceLighting(surfaceLighting == null || surfaceLighting).build();
        }

        @Override public boolean equals(Object other) {
            return other instanceof Light light && Arrays.equals(position, light.position)
                    && Objects.equals(type, light.type) && Objects.equals(kelvin, light.kelvin)
                    && range == light.range && intensity == light.intensity && density == light.density
                    && width == light.width && height == light.height && yaw == light.yaw && pitch == light.pitch
                    && Objects.equals(shadows, light.shadows)
                    && Objects.equals(innerAngle, light.innerAngle) && Objects.equals(outerAngle, light.outerAngle)
                    && Objects.equals(baseRadius, light.baseRadius) && Objects.equals(surfaceLighting, light.surfaceLighting);
        }

        @Override public int hashCode() { return Arrays.hashCode(position); }
    }

    private record Hud(boolean hideCrosshair, Rectangle[] rectangles, Label[] labels) {
        Hud {
            rectangles = rectangles == null ? new Rectangle[0] : rectangles;
            labels = labels == null ? new Label[0] : labels;
        }
    }
    private record Rectangle(int x, int y, int width, int height, int color, String anchor) {}
    private record Label(int x, int y, String text, int color, String anchor) {}
}
