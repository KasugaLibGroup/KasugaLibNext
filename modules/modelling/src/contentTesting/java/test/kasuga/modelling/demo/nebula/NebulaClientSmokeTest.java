package test.kasuga.modelling.demo.nebula;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import lib.kasuga.KasugaLib;
import lib.kasuga.rendering.effect.post.FullscreenPassRenderer;
import lib.kasuga.rendering.effect.post.MultiAttachmentRenderTarget;
import lib.kasuga.rendering.effect.post.graph.PostProcessGraphTarget;
import lib.kasuga.rendering.output.FrameTexture;
import lib.kasuga.rendering.output.gl.RgbaReadback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFormat;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Opt-in real client checks, including native Screen mouse events, GPU pixels, reload and cleanup. */
@EventBusSubscriber(modid = KasugaLib.MODID, value = Dist.CLIENT)
public final class NebulaClientSmokeTest {
    private static final boolean ENABLED = Boolean.getBoolean("kasuga.testNebula");
    private static final int FIRST_FRAME = Integer.getInteger("kasuga.nebula.firstFrame", 0);
    private static final long START = System.nanoTime();
    private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(
            Long.getLong("kasuga.nebula.timeoutSeconds", 600L));
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static int stage, frames, recorded;
    private static long lastProgress;
    private static long zeroCount, generation, stoppedDraws;
    private static boolean finished;
    private static CompletableFuture<Void> reload;
    private static CompletableFuture<Boolean> disconnectReady;
    private static int generationReadySince = -1;
    private static Process encoder;
    private static OutputStream video;
    private static int videoWidth, videoHeight;
    private static NebulaDemo.ReturnState origin;
    private static boolean originalHideGui;
    private static byte[] interactionBaseline;
    private static byte[] warpCruiseBaseline;
    private static byte[] warpCraftBaseline;
    private static byte[] cameraBaseline;
    private static byte[] shipMask;
    private static byte[] shipLightingBaseline;
    private static byte[] opticsBaseline;
    private static NebulaOpticsProbe opticsProbe;
    private static float[] cameraMatrixBefore;
    private static long recordEmittedStart;
    private static long opticsDrawStart;
    private static float recordTimeStart;
    private static double recordOpeningDistance;
    private static double chargeDistance, jumpDistance;
    private static double gpuPassSumMs, gpuPassMaxMs;
    private static int gpuTimedFrames;

    private NebulaClientSmokeTest() {}

    private static void backUpIsolatedCopy(Minecraft mc, BackupConfirmScreen screen) throws IOException {
        if (!Boolean.getBoolean("kasuga.nebula.copiedWorld") || REPORT.containsKey("copyBackupRequested")) return;
        if (!screen.getTitle().equals(Component.translatable("selectWorld.backupQuestion.experimental"))) return;
        Path client = directory().toRealPath().resolve("client");
        Path copy = client.resolve("saves/nebula-sim/level.dat");
        if (!mc.gameDirectory.toPath().toRealPath().equals(client) || !copy.toRealPath().equals(copy)) return;
        Component backup = Component.translatable("selectWorld.backupJoinConfirmButton");
        for (var child : screen.children()) {
            if (child instanceof Button button && button.active && button.getMessage().equals(backup)) {
                REPORT.put("copyBackupRequested", true);
                button.onPress();
                return;
            }
        }
    }

    @SubscribeEvent public static void after(RenderFrameEvent.Post event) {
        if (!ENABLED || finished) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (System.nanoTime() - START >= TIMEOUT_NANOS) {
                String screen = mc.screen == null ? "none" : mc.screen.getClass().getSimpleName() + " (" + mc.screen.getTitle().getString() + ")";
                throw new IllegalStateException("Client smoke timed out at stage " + stage + ", screen " + screen);
            }
            if (stage == 11) {
                if (mc.level != null) return; // disconnect renders nested progress frames before clearing the world
                check(NebulaDemo.idle(), "Disconnect left the session active");
                REPORT.put("activeDisconnectCleanup", true);
                finish(null);
                return;
            }
            if (mc.getOverlay() != null) return;
            if (stage == 0 && mc.screen instanceof BackupConfirmScreen screen) {
                backUpIsolatedCopy(mc, screen);
                return;
            }
            if (mc.player == null) return;
            if (stage == 0) {
                if (!NebulaDemo.active() || !(mc.screen instanceof NebulaScreen)) return;
                if (frames == 0) {
                    String renderer = GL11.glGetString(GL11.GL_RENDERER);
                    REPORT.put("renderer", renderer);
                    LogUtils.getLogger().info("NEBULA_RENDERER {}", renderer);
                    LogUtils.getLogger().info("NEBULA_STAGE preflight");
                    // A hidden GLFW window can be limited by monitor size or DPI.
                    // Size the actual game framebuffer before the first measurements.
                    RenderTarget target = mc.getMainRenderTarget();
                    int width = Integer.getInteger("kasuga.nebula.captureWidth", 0);
                    int height = Integer.getInteger("kasuga.nebula.captureHeight", 0);
                    if (width > 0 && height > 0 && (target.width != width || target.height != height)) {
                        target.resize(width, height, Minecraft.ON_OSX);
                        REPORT.put("captureResized", true);
                    }
                }
                frames++;
                if (frames == 18) NebulaDemo.measureGpuTime(true);
                // Async queries can complete together or several frames later. Count actual completed
                // samples, retaining the same minimum and performance threshold without waiting on GL.
                gpuTimedFrames = (int) NebulaDemo.completedGpuQueries();
                gpuPassSumMs = NebulaDemo.gpuPassTotalMs();
                gpuPassMaxMs = NebulaDemo.gpuPassMaxMs();
                if (frames < 40 || gpuTimedFrames < 15 && frames < 120) return;
                NebulaDemo.measureGpuTime(false);
                check(gpuTimedFrames >= 15, "GPU timer query did not collect enough samples: " + gpuTimedFrames);
                double gpuMeanMs = gpuPassSumMs / gpuTimedFrames;
                REPORT.put("gpuPassMeanMs", gpuMeanMs);
                REPORT.put("gpuAsyncSamples", gpuTimedFrames);
                REPORT.put("gpuPassMaxMs", gpuPassMaxMs);
                boolean enforceGpuBudget = Boolean.parseBoolean(
                        System.getProperty("kasuga.nebula.enforceGpuBudget", "true"));
                REPORT.put("gpuBudgetEnforced", enforceGpuBudget);
                if (enforceGpuBudget) check(gpuMeanMs < 45.0,
                        "GPU volume pass remained too slow (" + gpuMeanMs + " ms)");
                check(NebulaDemo.texturesAllocated(), "Prebaked and frame textures were not allocated");
                check(mc.level.dimension().equals(Level.END), "Not in the End");
                check(mc.player.getY() > 500, "Not at the clean observation point");
                check(NebulaDemo.drawCount() > 10, "Graph did not draw");
                check(GL20.glGetProgrami(NebulaDemo.shader().require().getId(), GL20.GL_LINK_STATUS) == GL11.GL_TRUE, "GPU shader did not link");
                int samplerLocation = GL20.glGetUniformLocation(NebulaDemo.shader().require().getId(), "DataSampler");
                int samplerUnit = samplerLocation < 0 ? -1 : GL20.glGetUniformi(NebulaDemo.shader().require().getId(), samplerLocation);
                check(samplerUnit == FullscreenPassRenderer.MINECRAFT_TEXTURE_UNITS,
                        "Texture buffer sampler was not assigned the first unit outside Minecraft's 2D slots: " + samplerUnit);
                int grid = NebulaPipeline.surfaceGrid(NebulaDemo.FILM_SAMPLES);
                RenderTarget gbuffer = NebulaDemo.target(NebulaPipeline.GBUFFER);
                check(gbuffer instanceof MultiAttachmentRenderTarget mrt
                        && mrt.colorAttachmentCount() == 3 && gbuffer.useDepth
                        && gbuffer.viewWidth == grid * NebulaDemo.renderWidth()
                        && gbuffer.viewHeight == grid * NebulaDemo.renderHeight(),
                        "Graph did not allocate the full-resolution three-attachment G-buffer and depth texture");
                REPORT.put("dataSamplerUnit", samplerUnit);
                REPORT.put("graphManagedMrt", true);
                check(NebulaDemo.starshipTriangleCount() >= 1_000,
                        "Standalone OBJ was not parsed into a GPU mesh");
                check(NebulaDemo.starshipPbrSlotsReady(),
                        "Albedo/normal/ORM/emissive PBR slots were not uploaded");
                REPORT.put("starshipObjTriangles", NebulaDemo.starshipTriangleCount());
                REPORT.put("filmSamples", NebulaDemo.FILM_SAMPLES);
                REPORT.put("surfaceGrid", java.util.List.of(gbuffer.viewWidth, gbuffer.viewHeight));
                REPORT.put("starshipPbrSlots", 4);
                Map<String, Integer> detailBindings = NebulaDemo.detailBindings();
                REPORT.put("starshipDetailTextures", detailBindings.size());
                REPORT.put("detailBindings", detailBindings);
                REPORT.put("renderer", GL11.glGetString(GL11.GL_RENDERER));
                REPORT.put("glVersion", GL11.glGetString(GL11.GL_VERSION));
                REPORT.put("dimension", mc.level.dimension().location().toString());
                REPORT.put("position", mc.player.position().toString());
                REPORT.put("nebulaWorldSize", "1344 x 768 x 960 blocks");
                REPORT.put("worldScale", NebulaDemo.WORLD_SCALE);
                check(NebulaDemo.renderWidth()==mc.getMainRenderTarget().width
                        && NebulaDemo.renderHeight()==mc.getMainRenderTarget().height,"Volume is not rendered at full resolution");
                REPORT.put("fullResolutionVolume",true);
                REPORT.put("shipScale",NebulaFlight.SHIP_SCALE);
                REPORT.put("defaultFrequencyHz", NebulaDemo.simulation().frequency());
                check(NebulaDemo.simulation().frequency() == .25f, "Default frequency was not reduced");
                check(mc.screen.children().isEmpty(), "Nebula screen still exposes a top-left widget");
                origin = NebulaDemo.originalState();
                originalHideGui = NebulaDemo.originalHideGui();
                save("nebula");
                NebulaDemo.simulation().frequency(0);
                check(NebulaDemo.simulation().frequency() == 0, "Zero frequency state is not available");
                zeroCount = NebulaDemo.simulation().emitted();
                next();
            } else if (stage == 1) {
                if (++frames < 65) return;
                check(NebulaDemo.simulation().emitted() == zeroCount, "Zero Hz emitted lightning");
                check(NebulaDemo.simulation().bolts().isEmpty(), "Old lightning did not expire");
                save("zero-frequency");
                // Warm-up and zero-frequency checks deliberately use live time. Freeze
                // the ship, cloud field and camera together for resolution-independent A/Bs.
                NebulaSimulation reference = NebulaDemo.simulation();
                reference.reset();
                reference.frequency(0);
                for (int tick = 0; tick < 100; tick++) reference.tick();
                reference.paused(true);
                REPORT.put("referenceTimeSeconds", reference.time(1));
                stage = 12; frames = 0;
            } else if (stage == 12) {
                if (++frames < 3) return;
                save("interaction-on");
                interactionBaseline = pixels();
                NebulaDemo.interaction(false);
                stage = 13; frames = 0;
            } else if (stage == 13) {
                if (++frames < 3) return;
                save("interaction-off");
                var wakeDiff = difference(pixels(), interactionBaseline);
                int totalPixels = mc.getMainRenderTarget().width * mc.getMainRenderTarget().height;
                check(((Number) wakeDiff.get("changedPixels")).intValue() >= totalPixels / 16,
                        "Wake did not disturb a broad region of cloud: " + wakeDiff);
                check(((Number) wakeDiff.get("brightenedPixels")).intValue() >= 8_000
                                && ((Number) wakeDiff.get("darkenedPixels")).intValue() >= 8_000,
                        "Wake did not both part ambient cloud and pile up rolling ridges: " + wakeDiff);
                REPORT.put("wakePixelDifference", wakeDiff);
                NebulaDemo.interaction(true);
                NebulaDemo.craftVisible(false);
                stage = 14; frames = 0;
            } else if (stage == 14) {
                if (++frames < 3) return;
                save("cuboid-hidden");
                REPORT.put("cuboidPixelDifference", difference(interactionBaseline,pixels()));
                interactionBaseline = null;
                NebulaDemo.craftVisible(true);
                stage = 15; frames = 0;
            } else if (stage == 15) {
                if (++frames < 3) return;
                save("core-on");
                interactionBaseline = pixels();
                NebulaDemo.core(false);
                stage = 16; frames = 0;
            } else if (stage == 16) {
                if (++frames < 3) return;
                save("core-off",false);
                REPORT.put("corePixelDifference",difference(interactionBaseline,pixels()));
                interactionBaseline = null;
                NebulaDemo.core(true);
                stage = 17; frames = 0;
            } else if (stage == 17) {
                if (++frames<3) return;
                save("detail-on");
                interactionBaseline=pixels();
                NebulaDemo.detail(false);
                stage=18;frames=0;
            } else if (stage == 18) {
                if (++frames<3) return;
                save("detail-off");
                REPORT.put("detailPixelDifference",difference(interactionBaseline,pixels()));
                NebulaDemo.detail(true);
                NebulaDemo.flash(0);
                stage=19;frames=0;
            } else if (stage == 19) {
                if (++frames<3) return;
                save("global-flash-off");
                interactionBaseline=pixels();
                NebulaDemo.flash(.85f);
                stage=20;frames=0;
            } else if (stage == 20) {
                if (++frames < 3) return;
                save("global-flash");
                var global = difference(interactionBaseline, pixels());
                check(((Number) global.get("changedPixels")).intValue() >= mc.getMainRenderTarget().width * mc.getMainRenderTarget().height / 4,
                        "Global lightning did not illuminate enough of the frame");
                REPORT.put("globalFlashPixelDifference", global);
                interactionBaseline = null;
                NebulaDemo.flash(-1);
                NebulaDemo.warpTimeProbe(2.0f);
                stage = 21; frames = 0;
            } else if (stage == 21) {
                if (++frames < 3) return;
                warpCruiseBaseline = pixels();
                NebulaDemo.warpTimeProbe(8.55f);
                stage = 22; frames = 0;
            } else if (stage == 22) {
                if (++frames < 3) return;
                save("warp-stretch");
                checkCameraUniform(NebulaDemo.simulation().time(1), 8.55f);
                NebulaDemo.warpTimeProbe(10.2f);
                stage = 23; frames = 0;
            } else if (stage == 23) {
                if (++frames < 3) return;
                save("warp-cruise");
                checkCameraUniform(NebulaDemo.simulation().time(1), 10.2f);
                var warpCruiseDiff = difference(warpCruiseBaseline, pixels());
                int totalPixels = mc.getMainRenderTarget().width * mc.getMainRenderTarget().height;
                check(((Number) warpCruiseDiff.get("changedPixels")).intValue() >= totalPixels / 4,
                        "Warp cruise did not change a large area of the frame: " + warpCruiseDiff);
                REPORT.put("warpCruisePixelDifference", warpCruiseDiff);
                warpCruiseBaseline = null;
                warpCraftBaseline = pixels();
                NebulaDemo.craftVisible(false);
                stage = 24; frames = 0;
            } else if (stage == 24) {
                if (++frames < 3) return;
                var warpCraftDiff = difference(warpCraftBaseline, pixels());
                check(((Number) warpCraftDiff.get("changedPixels")).intValue() >= 100
                                && ((Number) warpCraftDiff.get("maxChannelDifference")).intValue() >= 8,
                        "Starship was not visible during warp cruise: " + warpCraftDiff);
                REPORT.put("warpCraftPixelDifference", warpCraftDiff);
                warpCraftBaseline = null;
                NebulaDemo.craftVisible(true);
                NebulaDemo.warpTimeProbe(2);
                // Keep the acceptance view reproducible even when startup/test rendering takes longer.
                NebulaDemo.cameraTimeProbe(5);
                NebulaDemo.craftDebug(1);
                stage = 30; frames = 0;
            } else if (stage == 30 || stage == 33) {
                if (++frames < 3) return;
                shipMask = pixels();
                save(stage == 30 ? "ship-mask" : "warp-ship-mask", false);
                NebulaDemo.craftDebug(2);
                next();
            } else if (stage == 31 || stage == 34) {
                if (++frames < 3) return;
                save(stage == 31 ? "ship-surface" : "warp-ship-surface", false);
                REPORT.put(stage == 31 ? "shipSurface" : "warpShipSurface", shipMetrics(pixels(), stage == 31));
                NebulaDemo.craftDebug(0);
                next();
            } else if (stage == 32) {
                if (++frames < 3) return;
                save("ship-refined");
                REPORT.put("shipInScene", shipMetrics(pixels(), true));
                // Measure the new short secondary hull at the last steady cruise key,
                // after the lens kick and before either exit stretch or deceleration.
                NebulaDemo.warpTimeProbe(11.65f);
                NebulaDemo.craftDebug(1);
                // Warp stretch changes the projected hull footprint. Rebuild the debug mask
                // at the same warp state before measuring the refined image.
                stage = 33; frames = 0;
            } else if (stage == 35) {
                if (++frames < 3) return;
                save("warp-ship-refined");
                REPORT.put("warpShipInScene", shipMetrics(pixels(), false));
                NebulaDemo.craftDebug(2);
                next();
            } else if (stage == 36) {
                if (++frames < 3) return;
                shipLightingBaseline = pixels();
                NebulaDemo.core(false);
                next();
            } else if (stage == 37) {
                if (++frames < 3) return;
                save("ship-environment-off", false);
                REPORT.put("shipEnvironmentLighting", shipLightingDifference(shipLightingBaseline, pixels()));
                NebulaDemo.core(true);
                NebulaDemo.indirect(1);
                NebulaDemo.hullTexture(1);
                stage = 40; frames = 0;
            } else if (stage == 40) {
                if (++frames < 3) return;
                save("imagegen-material", false);
                shipLightingBaseline = pixels();
                NebulaDemo.hullTexture(0);
                next();
            } else if (stage == 41) {
                if (++frames < 3) return;
                save("hull-texture-off", false);
                REPORT.put("imagegenTextureDifference", shipLightingDifference(shipLightingBaseline, pixels(), "Imagegen hull texture"));
                NebulaDemo.hullTexture(1);
                NebulaDemo.indirect(0);
                next();
            } else if (stage == 42) {
                if (++frames < 3) return;
                save("diffuse-gi-off", false);
                REPORT.put("diffuseGiDifference", shipLightingDifference(shipLightingBaseline, pixels(), "Diffuse GI approximation"));
                shipLightingBaseline = null;
                NebulaDemo.indirect(1);
                NebulaDemo.craftDebug(0);
                NebulaDemo.smoke(1);
                next();
            } else if (stage == 43) {
                if (++frames < 3) return;
                save("warp-smoke-on");
                cameraBaseline = pixels();
                NebulaDemo.smoke(0);
                next();
            } else if (stage == 44) {
                if (++frames < 3) return;
                save("warp-smoke-off");
                // The baseline is captured with smoke on; reverse the comparison so
                // brightenedPixels describes the smoke contribution itself.
                var smokeDiff = difference(pixels(), cameraBaseline);
                int totalPixels = mc.getMainRenderTarget().width * mc.getMainRenderTarget().height;
                check(((Number) smokeDiff.get("changedPixels")).intValue() >= totalPixels / 20,
                        "Warp smoke did not change a meaningful volume: " + smokeDiff);
                check(((Number) smokeDiff.get("brightenedPixels")).intValue() >= totalPixels / 200,
                        "Warp smoke did not add a readable scattering trail: " + smokeDiff);
                REPORT.put("warpSmokeDifference", smokeDiff);
                cameraBaseline = null;
                shipMask = null;
                NebulaDemo.smoke(1);
                NebulaDemo.warpTimeProbe(2);
                NebulaDemo.cameraTimeProbe(0);
                stage = 25; frames = 0;
            } else if (stage == 25) {
                if (++frames < 3) return;
                save("camera-drift-start");
                checkCameraUniform(0, 2);
                cameraBaseline = pixels();
                cameraMatrixBefore = cameraMatrix();
                NebulaDemo.cameraTimeProbe(5);
                stage = 26; frames = 0;
            } else if (stage == 26) {
                if (++frames < 3) return;
                save("camera-drift-end");
                checkCameraUniform(5, 2);
                var drift = difference(cameraBaseline, pixels());
                check(((Number) drift.get("changedPixels")).intValue()
                                >= mc.getMainRenderTarget().width * mc.getMainRenderTarget().height / 20,
                        "Automatic camera motion did not produce visible parallax: " + drift);
                var after = cameraMatrix();
                double translation = 0;
                for (int i = 12; i < 15; i++) translation += Math.pow(after[i] - cameraMatrixBefore[i], 2);
                check(Math.sqrt(translation) > .5, "Automatic camera did not translate around the frozen ship");
                REPORT.put("automaticCameraPixelDifference", drift);
                REPORT.put("automaticCameraTravel", Math.sqrt(translation));
                REPORT.put("cameraPoseUniformMatches", true);
                cameraBaseline = null; cameraMatrixBefore = null;
                NebulaDemo.cameraTimeProbe(-1);
                NebulaDemo.warpTimeProbe(-1);
                // A slow frame can span a whole 2 Hz period and miss every leader.
                // Let the simulation emit both strikes, then hold the second for readback.
                NebulaSimulation storm = NebulaDemo.simulation();
                storm.frequency(NebulaSimulation.MAX_FREQUENCY);
                check(storm.frequency() == 2, "Maximum frequency state is not two Hz");
                storm.paused(false);
                long before = storm.emitted();
                for (int tick = 0; tick < 20; tick++) storm.tick();
                storm.paused(true);
                check(storm.emitted() - before == 2, "Expected two lightning strikes in one second");
                stage = 2; frames = 0;
            } else if (stage == 2) {
                if (++frames < 3) return;
                check(NebulaDemo.renderedPeak() > .65f, "Missing rendered lightning peak");
                REPORT.put("lightningPeak", NebulaDemo.renderedPeak());
                save("lightning");
                if (!NebulaCinematic.enabled()) {
                    beginCapture();
                    return;
                }
                LogUtils.getLogger().info("NEBULA_STAGE lighting");
                boolean pictureOnly = Boolean.getBoolean("kasuga.nebula.pictureOnly");
                REPORT.put("pictureOnly", pictureOnly);
                if (!pictureOnly) checkSoundtrack(mc);
                NebulaSimulation film = NebulaDemo.simulation();
                film.reset(true);
                for (int tick = 0; tick < 895; tick++) film.tick();
                film.paused(true);
                NebulaDemo.craftDebug(1);
                stage = 50;
                frames = 0;
            } else if (stage == 50) {
                if (++frames < 3) return;
                shipMask = pixels();
                NebulaDemo.craftDebug(0);
                next();
            } else if (stage == 51) {
                if (++frames < 3) return;
                verifyFilmTargets();
                save("cinematic-gi-on", false);
                shipLightingBaseline = pixels();
                NebulaDemo.indirect(0);
                next();
            } else if (stage == 52) {
                if (++frames < 3) return;
                save("cinematic-gi-off", false);
                REPORT.put("cinematicGiDifference", shipLightingDifference(shipLightingBaseline, pixels(), "Cinematic GI"));
                shipLightingBaseline = null;
                shipMask = null;
                NebulaDemo.indirect(1);
                startOpticsProbe();
                next();
            } else if (stage == 53) {
                if (!finishOpticsProbe("Bridge")) return;
                opticsBaseline = pixels();
                save("cinematic-optics-on", false);
                next();
            } else if (stage == 54) {
                if (++frames < 2) return;
                Map<String, Object> paused = pixelDelta(opticsBaseline, pixels(), 1);
                REPORT.put("cinematicPauseDifference", paused);
                check(((Number) paused.get("maxChannelDifference")).intValue() <= 1, "Film changed while paused");
                NebulaDemo.hullTexture(0);
                next();
            } else if (stage == 55) {
                if (++frames < 2) return;
                save("cinematic-materials-off", false);
                REPORT.put("cinematicMaterialDifference", difference(opticsBaseline, pixels()));
                NebulaDemo.hullTexture(1);
                NebulaDemo.opticsParameters().setFloat("EdgeStrength", 0f);
                startOpticsProbe();
                next();
            } else if (stage == 56) {
                if (!finishOpticsProbe("BridgeNoAA")) return;
                checkOptics("EdgeStrength", "aa");
                NebulaDemo.opticsParameters().setFloat("GrainStrength", 0f);
                next();
            } else if (stage == 57) {
                if (++frames < 2) return;
                checkOptics("GrainStrength", "grain");
                NebulaSimulation film = NebulaDemo.simulation();
                film.reset(true);
                for (int tick = 0; tick < 1840; tick++) film.tick();
                film.paused(true);
                startOpticsProbe();
                next();
            } else if (stage == 58) {
                if (!finishOpticsProbe("Charge")) return;
                opticsBaseline = pixels();
                save("cinematic-bloom-on", false);
                NebulaDemo.opticsParameters().setFloat("BloomStrength", 0f);
                next();
            } else if (stage == 59) {
                if (++frames < 2) return;
                checkOptics("BloomStrength", "bloom");
                opticsBaseline = null;
                beginCapture();
            } else if (stage == 3) {
                int target = Integer.getInteger("kasuga.nebula.recordFrames", 0);
                if (recorded < target) { record(); return; }
                LogUtils.getLogger().info("NEBULA_STAGE encoding");
                closeVideo();
                if (NebulaDemo.simulation().cinematic() && target > 0) {
                    long opticsFrames = NebulaDemo.opticsDrawCount() - opticsDrawStart;
                    check(opticsFrames >= target, "Cinematic optics pass did not render the full take");
                    REPORT.put("cinematicOpticsFrames", opticsFrames);
                    NebulaDemo.measureGpuTime(false);
                    long samples = NebulaDemo.completedGpuQueries();
                    if (samples > 0) {
                        REPORT.put("recordGpu", Map.of("samples", samples,
                                "meanMs", NebulaDemo.gpuPassTotalMs() / samples,
                                "maxMs", NebulaDemo.gpuPassMaxMs()));
                    }
                }
                NebulaDemo.capture(false);
                // Finish the resource-reload and input checks on the reference rig, without playback.
                if (NebulaDemo.simulation().cinematic()) NebulaDemo.simulation().reset();
                generation = NebulaDemo.shader().generation();
                LogUtils.getLogger().info("NEBULA_STAGE reload");
                reload = mc.reloadResourcePacks();
                next();
            } else if (stage == 4) {
                if (!reload.isDone() || !NebulaDemo.shader().isReady() || ++frames < 20) return;
                reload.join();
                LogUtils.getLogger().info("NEBULA_STAGE checking");
                check(NebulaDemo.shader().generation() > generation, "Reload did not replace shader generation");
                check(mc.screen instanceof NebulaScreen, "Resource reload replaced the control screen");
                save("after-reload");
                REPORT.put("reloadGeneration", NebulaDemo.shader().generation());
                check(NebulaDemo.starshipAssetGeneration() == NebulaDemo.shader().generation(), "OBJ/PBR generation was not reloaded");
                REPORT.put("starshipReloadGeneration", NebulaDemo.starshipAssetGeneration());
                check(NebulaDemo.detailBindings().equals(REPORT.get("detailBindings")), "Lost detail samplers on reload");
                NebulaDemo.simulation().paused(true);
                // Exercise actual framebuffer resize and Screen re-init, not just a changed uniform.
                org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 800, 500);
                next();
            } else if (stage == 5) {
                if (++frames < 20) return;
                save("resized");
                check(mc.screen instanceof NebulaScreen, "Resize lost the Nebula control screen");
                check(mc.screen.children().isEmpty(), "Resize recreated a top-left widget");
                check(NebulaDemo.simulation().frequency() == .25f, "Resize changed the preserved default frequency");
                REPORT.put("resizeAndUiHidden", true);
                cameraBaseline = pixels();
                cameraMatrixBefore = cameraMatrix();
                check(mc.screen.mouseClicked(mc.screen.width - 20, mc.screen.height - 20, 1), "Camera drag click was not handled");
                check(mc.screen.mouseDragged(mc.screen.width - 60, mc.screen.height - 20, 1, -40, 0), "Camera drag was not handled");
                mc.screen.mouseReleased(mc.screen.width - 60, mc.screen.height - 20, 1);
                next();
            } else if (stage == 6) {
                if (++frames < 15) return;
                save("camera-parallax");
                // The volume now fills the image, so its centroid need not move. Compare actual paused pixels and GPU view.
                REPORT.put("cameraOrbitPixelDifference", difference(cameraBaseline,pixels()));
                float[] after = cameraMatrix();
                double matrixChange = 0;
                for (int i = 0; i < 16; i++) matrixChange += Math.abs(after[i]-cameraMatrixBefore[i]);
                check(matrixChange > .01, "Camera drag did not change the GPU view matrix");
                REPORT.put("cameraMatrixChange",matrixChange);
                cameraBaseline = null; cameraMatrixBefore = null;
                REPORT.put("worldSpaceCameraDrag", true);
                check(mc.screen.keyPressed(256, 0, 0), "Escape was not handled");
                stoppedDraws = NebulaDemo.drawCount();
                next();
            } else if (stage == 7) {
                if (++frames < 30) return;
                check(NebulaDemo.idle(), "Escape left the session active");
                check(NebulaDemo.drawCount() == stoppedDraws, "Stopped graph still draws");
                check(!(mc.screen instanceof NebulaScreen), "Escape left the controls open");
                check(NebulaDemo.lastQueryDeleteVerified(), "Escape did not delete GPU timer queries");
                check(!NebulaDemo.texturesAllocated() && NebulaDemo.lastTextureDeleteVerified(),
                        "Escape did not release custom GL textures");
                checkRestored();
                REPORT.put("escapeRestoresPlayer", true);
                check(NebulaDemo.start(), "Restart failed");
                next();
            } else if (stage == 8) {
                if (!NebulaDemo.active() || ++frames < 15) return;
                check(NebulaDemo.texturesAllocated(), "Restart did not recreate custom GL textures");
                NebulaDemo.stop(); NebulaDemo.stop();
                next();
            } else if (stage == 9) {
                if (++frames < 20) return;
                check(NebulaDemo.idle(), "Repeated stop is not idempotent");
                check(!NebulaDemo.texturesAllocated() && NebulaDemo.lastTextureDeleteVerified(),
                        "Repeated stop left custom GL textures allocated");
                REPORT.put("texturesReleasedOnStop", true);
                check(!NebulaDemo.graphTargetsAllocated(), "Stopped graph retained its managed targets");
                REPORT.put("graphTargetsReleasedOnStop", true);
                check(NebulaDemo.lastQueryDeleteVerified(), "Repeated stop left GPU timer queries allocated");
                REPORT.put("timerQueriesReleasedOnStop", true);
                checkRestored();
                REPORT.put("restartAndIdempotentStop", true);
                check(NebulaDemo.start(), "Start before disconnect failed");
                next();
            } else if (stage == 10) {
                if (!NebulaDemo.active() || ++frames < 15) return;
                if (!generationSettled(mc)) return;
                REPORT.put("disconnectGenerationSettled", true);
                stage = 11;
                mc.level.disconnect();
                mc.disconnect();
            }
        } catch (Throwable problem) { finish(problem); }
    }

    private static void next() { stage++; frames = 0; }

    /** Do not race vanilla's shutdown unload loop against a just-teleported player's generation tasks. */
    private static boolean generationSettled(Minecraft mc) {
        if (disconnectReady != null) {
            if (!disconnectReady.isDone()) return false;
            boolean ready = disconnectReady.join();
            disconnectReady = null;
            if (ready) return true;
        }
        var server = mc.getSingleplayerServer();
        check(server != null, "Integrated server vanished before disconnect");
        disconnectReady = CompletableFuture.supplyAsync(() -> {
            try {
                // Test-only inspection: getChunks is protected; no production accessor/mixin is needed.
                var getChunks = ChunkMap.class.getDeclaredMethod("getChunks");
                getChunks.setAccessible(true);
                boolean ready = true;
                for (var level : server.getAllLevels()) {
                    var source = level.getChunkSource();
                    @SuppressWarnings("unchecked")
                    var holders = (Iterable<ChunkHolder>) getChunks.invoke(source.chunkMap);
                    for (var holder : holders) ready &= holder.isReadyForSaving();
                    ready &= source.getPendingTasksCount() == 0 && !source.getLightEngine().hasLightWork();
                }
                if (!ready) generationReadySince = -1;
                else if (generationReadySince < 0) generationReadySince = server.getTickCount();
                return ready && server.getTickCount() - generationReadySince >= 20;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot inspect chunk generation before disconnect", failure);
            }
        }, server);
        return false;
    }

    private static float[] cameraMatrix() {
        int program = NebulaDemo.shader().require().getId();
        var matrix = new float[16];
        GL20.glGetUniformfv(program,GL20.glGetUniformLocation(program,"InverseView"),matrix);
        return matrix;
    }

    private static void checkCameraUniform(float cameraTime, float warpTime) {
        var mc = Minecraft.getInstance();
        var target = mc.getMainRenderTarget();
        var pose = NebulaFlight.sample(NebulaDemo.simulation().time(1));
        var camera = NebulaFlight.camera(pose, NebulaFlight.sampleWarp(warpTime), cameraTime,
                target.width, target.height, 0, 0);
        float[] expected = NebulaFlight.inverseView(camera, new org.joml.Matrix4f()).get(new float[16]);
        float[] actual = cameraMatrix();
        for (int i = 0; i < 16; i++) check(Math.abs(expected[i] - actual[i]) < .0001f,
                "GPU camera discarded part of the sampled pose at matrix element " + i);
    }

    private static Map<String, Object> shipMetrics(byte[] rgba, boolean cruise) {
        var target = Minecraft.getInstance().getMainRenderTarget();
        int w = target.width, h = target.height;
        int count = 0, highlights = 0, minX = w, minY = h, maxX = 0, maxY = 0;
        double luminance = 0;
        // The exact white SDF mask separates the entire hull from cloud/particles and the darker native GUI.
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int k = (y * w + x) * 4;
            if ((shipMask[k] & 255) < 250 || (shipMask[k + 1] & 255) < 250 || (shipMask[k + 2] & 255) < 250) continue;
            int r = rgba[k] & 255, g = rgba[k + 1] & 255, b = rgba[k + 2] & 255;
            luminance += r * .2126 + g * .7152 + b * .0722;
            if (Math.max(r, Math.max(g, b)) >= 235) highlights++;
            count++;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        double coverage = count / (double) (w * h);
        check(coverage >= (cruise ? .01 : .004), "Close shot still leaves the ship too small: " + coverage);
        double mean = luminance / count, highlightFraction = highlights / (double) count;
        check(mean > (cruise ? 22 : 20) && mean < 100, "Ship is invisible or too bright: mean luma=" + mean);
        check(highlightFraction < .05, "Ship has too many local highlights: " + highlightFraction);
        check(minX > w * .2 && maxX < w * .8 && minY > h * .25 && maxY < h * .85,
                "Ship silhouette escaped the central frame");
        return Map.of("pixels", count, "coverage", coverage, "meanLuminance", mean,
                "highlightFraction", highlightFraction, "bounds", java.util.List.of(minX, minY, maxX, maxY));
    }

    private static Map<String, Object> shipLightingDifference(byte[] on, byte[] off) {
        return shipLightingDifference(on, off, "Nebula source");
    }

    private static Map<String, Object> shipLightingDifference(byte[] on, byte[] off, String effect) {
        int count = 0, changed = 0;
        double onLuma = 0, offLuma = 0;
        for (int k = 0; k < shipMask.length; k += 4) {
            if ((shipMask[k] & 255) < 250 || (shipMask[k + 1] & 255) < 250 || (shipMask[k + 2] & 255) < 250) continue;
            count++;
            int max = 0;
            for (int c = 0; c < 3; c++) max = Math.max(max, Math.abs((on[k + c] & 255) - (off[k + c] & 255)));
            if (max >= 3) changed++;
            onLuma += (on[k] & 255) * .2126 + (on[k + 1] & 255) * .7152 + (on[k + 2] & 255) * .0722;
            offLuma += (off[k] & 255) * .2126 + (off[k + 1] & 255) * .7152 + (off[k + 2] & 255) * .0722;
        }
        check(count > 0 && changed >= count / 10, effect + " did not change the actual hull");
        if (!effect.equals("Imagegen hull texture"))
            check(onLuma > offLuma, effect + " did not illuminate the isolated hull");
        return Map.of("hullPixels", count, "changedPixels", changed,
                "sourceOnMeanLuminance", onLuma / count, "sourceOffMeanLuminance", offLuma / count);
    }

    private static Map<String,Object> difference(byte[] before, byte[] after) {
        Map<String, Object> metrics = pixelDelta(before, after, 3);
        int changed = ((Number) metrics.get("changedPixels")).intValue();
        int max = ((Number) metrics.get("maxChannelDifference")).intValue();
        check(changed >= 100 && max >= 8, "No observable A/B pixel difference: changed=" + changed + ", max=" + max);
        return metrics;
    }

    private static Map<String, Object> pixelDelta(byte[] before, byte[] after, int threshold) {
        check(before.length == after.length, "A/B framebuffer dimensions changed");
        int changed = 0, brightened = 0, darkened = 0, max = 0;
        long total = 0;
        for (int i = 0; i < before.length; i += 4) {
            int delta = 0, lumaDelta = 0;
            for (int channel = 0; channel < 3; channel++) {
                int b = before[i+channel] & 255, a = after[i+channel] & 255;
                int d = Math.abs(b - a);
                delta = Math.max(delta, d); total += d;
                lumaDelta += a - b;
            }
            max = Math.max(max, delta);
            if (delta >= threshold) {
                changed++;
                if (lumaDelta > 0) brightened++;
                else if (lumaDelta < 0) darkened++;
            }
        }
        return Map.of("changedPixels", changed, "brightenedPixels", brightened, "darkenedPixels", darkened,
                "maxChannelDifference", max, "meanAbsoluteDifference", total / (before.length * .75));
    }

    private static void checkRestored() {
        var mc = Minecraft.getInstance();
        check(mc.level.dimension().equals(origin.dimension()), "Original dimension was not restored");
        check(mc.player.position().distanceTo(origin.position()) < .001, "Original position was not restored");
        check(mc.gameMode.getPlayerMode() == origin.gameMode(), "Original game mode was not restored");
        check(mc.player.getAbilities().flying == origin.flying(), "Original flight flag was not restored");
        check(mc.options.hideGui == originalHideGui, "Original HUD visibility was not restored");
    }

    private static byte[] pixels() {
        var target = Minecraft.getInstance().getMainRenderTarget();
        return RgbaReadback.copy(new FrameTexture(target.frameBufferId,
                target.getColorTextureId(), target.width, target.height));
    }

    private static void save(String name) throws Exception {
        save(name,true);
    }

    private static void save(String name, boolean expectVisibleCloud) throws Exception {
        var target = Minecraft.getInstance().getMainRenderTarget();
        byte[] rgba = pixels();
        int colored = 0, transparent = 0, highlights = 0;
        long sumX = 0;
        for (int i = 0; i < rgba.length; i += 4) {
            int r = rgba[i] & 255, g = rgba[i+1] & 255, b = rgba[i+2] & 255;
            if (r > 240 && g > 240 && b > 240) highlights++;
            if (Math.max(r, Math.max(g, b)) > 35 && b > r * .8 && i / 4 / target.width > target.height / 4) {
                colored++;
                sumX += i / 4 % target.width;
            }
            if ((rgba[i+3] & 255) != 255) transparent++;
        }
        if (expectVisibleCloud) check(colored > target.width * target.height / 60, "No visible nebula pixels");
        check(transparent == 0, "Output contains transparent pixels");
        double highlightFraction = highlights/(double)(target.width*target.height);
        if (name.equals("lightning") || name.equals("global-flash")) check(highlightFraction < .15,
                "Lightning washed out the cloud structure: white fraction="+highlightFraction);
        if (name.equals("warp-stretch") || name.equals("warp-cruise")) check(highlightFraction < .18,
                "Warp visual washed out the screen: white fraction=" + highlightFraction);
        var image = new BufferedImage(target.width, target.height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < target.height; y++) for (int x = 0; x < target.width; x++) {
            int k = (y * target.width + x) * 4;
            image.setRGB(x, y, 0xFF000000 | (rgba[k] & 255) << 16 | (rgba[k+1] & 255) << 8 | rgba[k+2] & 255);
        }
        Files.createDirectories(directory());
        ImageIO.write(image, "PNG", directory().resolve(name + ".png").toFile());
        REPORT.put(name, Map.of("width", target.width, "height", target.height, "coloredPixels", colored,
                "transparentPixels", transparent, "emitted", NebulaDemo.simulation().emitted(), "centerX", sumX / (double) colored,
                "whiteHighlightFraction",highlightFraction));
    }

    /** The headless client is muted. Check the same sound event, resource and decoder used for playback. */
    private static void checkSoundtrack(Minecraft client) throws IOException {
        SimpleSoundInstance mix = NebulaCinematicAudio.soundtrack();
        check(mix.resolve(client.getSoundManager()) != null, "Missing cinematic sound event");
        Sound sound = mix.getSound();
        check(sound.shouldStream() && mix.isRelative() && !mix.isLooping(), "Expected one relative audio stream");
        check(mix.getVolume() == 1f && mix.getPitch() == 1f, "Cinematic sound gain or speed changed");
        try (InputStream input = client.getResourceManager().open(sound.getPath());
             JOrbisAudioStream stream = new JOrbisAudioStream(input)) {
            AudioFormat format = stream.getFormat();
            check(format.getChannels() == 2 && format.getSampleRate() == 48000, "Expected 48 kHz stereo");
            int bytes = stream.readAll().remaining();
            double seconds = bytes / (format.getFrameSize() * (double) format.getSampleRate());
            // Vorbis can include padding at the granule boundary in JOrbis.
            check(Math.abs(seconds - NebulaCinematic.DURATION) < .05, "Audio duration mismatch " + seconds);
            REPORT.put("cinematicSound", Map.of("path", sound.getPath().toString(), "sampleRate", format.getSampleRate(),
                    "channels", format.getChannels(), "seconds", seconds, "gain", mix.getVolume()));
        }
    }

    private static void startOpticsProbe() {
        opticsProbe = new NebulaOpticsProbe();
        NebulaDemo.opticsProbe(opticsProbe);
    }

    private static boolean finishOpticsProbe(String shot) {
        if (!opticsProbe.complete()) return false;
        NebulaDemo.opticsProbe(null);
        REPORT.put("opticsWall" + shot, opticsProbe.statistics());
        opticsProbe = null;
        return true;
    }

    private static void checkOptics(String uniform, String name) throws Exception {
        try {
            save("cinematic-" + name + "-off", false);
            Map<String, Object> delta = pixelDelta(opticsBaseline, pixels(), 1);
            REPORT.put("cinematic" + uniform + "Difference", delta);
            int changed = ((Number) delta.get("changedPixels")).intValue();
            int peak = ((Number) delta.get("maxChannelDifference")).intValue();
            check(changed >= 100 && peak >= (uniform.equals("GrainStrength") ? 1 : 3), uniform + " has no effect");
        } finally {
            NebulaDemo.opticsParameters().reset(uniform);
        }
    }

    private static void beginCapture() {
        NebulaSimulation simulation = NebulaDemo.simulation();
        simulation.reset(NebulaCinematic.enabled());
        // Re-render an individual shot with the same lightning history, camera
        // and warp state as a full take. Only skip the preceding GPU draws.
        int fps = captureFps();
        check(FIRST_FRAME >= 0 && FIRST_FRAME < NebulaCinematic.DURATION * fps, "Invalid start frame");
        for (int i = 0; i < FIRST_FRAME; i++) simulation.captureFrame(fps);
        REPORT.put("firstFrame", FIRST_FRAME);
        opticsDrawStart = NebulaDemo.opticsDrawCount();
        if (simulation.cinematic() && Integer.getInteger("kasuga.nebula.recordFrames", 0) > 0) {
            NebulaDemo.measureGpuTime(true);
        }
        REPORT.put("cinematic", NebulaDemo.simulation().cinematic());
        NebulaDemo.capture(true);
        REPORT.put("frequencyStatePreserved", NebulaDemo.simulation().frequency() == .25f);
        stage = 3;
        frames = 0;
    }

    private static void record() throws Exception {
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (video == null) {
            Files.createDirectories(directory());
            videoWidth = target.width; videoHeight = target.height;
            int width = Integer.getInteger("kasuga.nebula.captureWidth", 0);
            int height = Integer.getInteger("kasuga.nebula.captureHeight", 0);
            check(width == 0 || width == videoWidth, "Unexpected recording width " + videoWidth);
            check(height == 0 || height == videoHeight, "Unexpected recording height " + videoHeight);
            REPORT.put("captureWidth", videoWidth);
            REPORT.put("captureHeight", videoHeight);
            LogUtils.getLogger().info("NEBULA_STAGE rendering");
            check(NebulaDemo.simulation().frequency() == .25f, "Recording did not restore the sparse default frequency");
            recordEmittedStart = NebulaDemo.simulation().emitted();
            recordTimeStart = NebulaDemo.simulation().time(1);
            check(Math.abs(recordTimeStart * captureFps() - FIRST_FRAME) < .001f, "Incorrect first video frame");
            REPORT.put("recordStartSeconds", recordTimeStart);
            REPORT.put("recordFrequencyHz",NebulaDemo.simulation().frequency());
            REPORT.put("recordFps", captureFps());
            encoder = new ProcessBuilder("ffmpeg", "-y", "-f", "rawvideo", "-pixel_format", "rgba", "-video_size",
                    videoWidth + "x" + videoHeight, "-framerate", Integer.toString(captureFps()), "-i", "pipe:0",
                    "-vf", "scale=out_color_matrix=bt709", "-colorspace", "bt709", "-color_primaries", "bt709",
                    "-color_trc", "bt709", "-c:v", "libx264", "-preset", "fast", "-crf", "16", "-pix_fmt", "yuv420p",
                    directory().resolve("nebula-sim.mp4").toString())
                    .redirectError(directory().resolve("ffmpeg.log").toFile()).start();
            video = encoder.getOutputStream();
        }
        check(target.width == videoWidth && target.height == videoHeight, "Video framebuffer changed size");
        video.write(pixels()); recorded++;
        int frameTarget = Integer.getInteger("kasuga.nebula.recordFrames", 0);
        long now = System.nanoTime();
        if (frameTarget > 0 && (recorded == 1 || recorded == frameTarget || now - lastProgress >= 1_000_000_000L)) {
            lastProgress = now;
            int percent = recorded * 100 / frameTarget;
            LogUtils.getLogger().info("NEBULA_RENDER_PROGRESS {}% ({}/{})", percent, recorded, frameTarget);
        }
        if (NebulaDemo.simulation().cinematic()) {
            int frame = FIRST_FRAME + recorded - 1;
            int fps = captureFps();
            saveCinematicStill(frame, fps);
            if (frame == Math.round(71.5f * fps)) verifyLanding();
            if (frame == Math.round(NebulaCinematic.WARP_CHARGE * fps)) {
                chargeDistance = renderedCameraDistance();
                REPORT.put("chargeCameraDistance", chargeDistance);
            }
            if (frame == Math.round(94.2f * fps)) {
                jumpDistance = renderedCameraDistance();
                REPORT.put("jumpCameraDistance", jumpDistance);
            }
        }
        if (recorded == 1) {
            save("opening-shot");
            recordOpeningDistance = renderedCameraDistance();
            REPORT.put("openingCameraDistance", recordOpeningDistance);
        }
        if (recorded == Integer.getInteger("kasuga.nebula.recordFrames", 0)) {
            save("ending-shot");
            double distance = renderedCameraDistance();
            REPORT.put("endingCameraDistance", distance);
            if (NebulaDemo.simulation().cinematic()) {
                int fps = captureFps();
                if (FIRST_FRAME <= NebulaCinematic.WARP_CHARGE * fps && FIRST_FRAME + recorded == NebulaCinematic.DURATION * fps) {
                    check(jumpDistance > chargeDistance * 1.4, "Missing pullback at ignition");
                    check(distance > jumpDistance * 2 && distance < 17, "Lost distant tracking shot");
                    int program = NebulaDemo.shader().require().getId();
                    for (String channel : new String[]{"WarpActive", "WarpCharge"}) {
                        float value = GL20.glGetUniformf(program, GL20.glGetUniformLocation(program, channel));
                        check(value > .99f, "Warp dropped before last frame: " + channel);
                        REPORT.put("ending" + channel, value);
                    }
                }
            } else if (recordTimeStart == 0 && recorded >= 15 * captureFps()) {
                check(distance >= recordOpeningDistance * 3, "Recorded ending did not pull back from the opening");
                REPORT.put("recordedNearToWide", true);
            }
        }
    }

    // Read back the presented framebuffer before H.264 conversion and chroma subsampling.
    private static void saveCinematicStill(int frame, int fps) throws Exception {
        if (frame == Math.round(6f * fps)) save("01-terminal", false);
        if (frame == Math.round(19.5f * fps)) save("02-launch", false);
        if (frame == Math.round(31.5f * fps)) save("02a-rendezvous", false);
        if (frame == Math.round(34.5f * fps)) save("02b-stern", false);
        if (frame == Math.round(NebulaCinematic.HULL_PASS * fps)) save("02c-skimming", false);
        if (frame == Math.round(40f * fps)) save("03-registry", false);
        if (frame == Math.round(46f * fps)) save("04-bridge", false);
        if (frame == Math.round(50.8f * fps)) save("04a-deflector", false);
        if (frame == Math.round(53.1f * fps)) save("04b-collector", false);
        if (frame == Math.round(56.6f * fps)) save("04c-pylon", false);
        if (frame == Math.round(63.6f * fps)) save("05-approach", false);
        if (frame == Math.round(67.5f * fps)) save("05a-deck", false);
        if (frame == Math.round(71.5f * fps)) save("05b-landing", false);
        if (frame == Math.round(76.7f * fps)) save("06-impulse", false);
        if (frame == Math.round(82.5f * fps)) save("07-port", false);
        if (frame == Math.round(85.8f * fps)) save("07a-profile", false);
        if (frame == Math.round(87.8f * fps)) save("07b-flight", false);
        if (frame == Math.round(90.5f * fps)) save("07c-closed", false);
        if (frame == Math.round(91.5f * fps)) save("07d-deploy", false);
        if (frame == Math.round(92f * fps)) save("08-charge", false);
        if (frame == Math.round((NebulaCinematic.IGNITION + .12f) * fps)) save("09-stretch", false);
        if (frame == Math.round(94.2f * fps)) save("10-warp", false);
        if (frame == Math.round(95.1f * fps)) save("11-wake", false);
        if (frame == Math.round(99f * fps)) save("12-cruise", false);
    }

    private static void verifyFilmTargets() {
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        Map<String, Object> sizes = new LinkedHashMap<>();
        try {
            for (PostProcessGraphTarget key : new PostProcessGraphTarget[]{NebulaPipeline.GBUFFER,
                    NebulaPipeline.REFLECTORS, NebulaPipeline.IRRADIANCE, NebulaPipeline.VOLUME,
                    NebulaPipeline.GLOW, NebulaPipeline.HALO}) {
                RenderTarget target = NebulaDemo.target(key);
                MultiAttachmentRenderTarget mrt = (MultiAttachmentRenderTarget) target;
                for (int i = 0; i < mrt.colorAttachmentCount(); i++) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, mrt.colorTexture(i));
                    check(levelParameter(GL11.GL_TEXTURE_WIDTH) == target.width
                            && levelParameter(GL11.GL_TEXTURE_HEIGHT) == target.height
                            && levelParameter(GL11.GL_TEXTURE_INTERNAL_FORMAT) == GL30.GL_RGBA16F,
                            "Incorrect cinematic target " + key.id());
                }
                int depthBits = 0;
                if (target.useDepth) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, target.getDepthTextureId());
                    depthBits = levelParameter(GL14.GL_TEXTURE_DEPTH_SIZE);
                    check(depthBits >= 24, "Low precision depth on " + key.id());
                }
                sizes.put(key.id().getPath(), Map.of("width", target.width, "height", target.height,
                        "rgba16f", mrt.colorAttachmentCount(), "depthBits", depthBits));
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
        REPORT.put("cinematicTargets", sizes);
    }

    private static int levelParameter(int parameter) {
        return GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, parameter);
    }

    private static void verifyLanding() {
        int program = NebulaDemo.shader().require().getId();
        float scale = GL20.glGetUniformf(program, GL20.glGetUniformLocation(program, "ShipScale"));
        float[] boat = new float[4];
        GL20.glGetUniformfv(program, GL20.glGetUniformLocation(program, "ShuttlePose"), boat);
        Vector3f origin = vectorUniform(program, "CraftPosition");
        Vector3f forward = vectorUniform(program, "CraftForward");
        Vector3f bow = new Vector3f(origin).fma(.5731f * scale, forward);
        Vector3f stern = new Vector3f(origin).fma(NebulaCinematic.STERN * scale, forward);
        double length = NebulaCinematic.toBlocks(bow).distanceTo(NebulaCinematic.toBlocks(stern));
        check(Math.abs(length - 725) < .01, "GPU hull length in blocks " + length);
        Vec3 anchor = NebulaCinematic.toBlocks(vectorUniform(program, "BerthOrigin"));
        check(anchor.distanceTo(NebulaDemo.CENTER) < .001, "Incorrect berth anchor");
        Vector3f centre = new Vector3f(origin).fma(boat[0] * scale, vectorUniform(program, "CraftRight"))
                .fma(boat[1] * scale, vectorUniform(program, "CraftUp")).fma(boat[2] * scale, forward);
        Vec3 landed = NebulaCinematic.toBlocks(centre);
        Vec3 expected = NebulaCinematic.berthBlocks(NebulaCinematic.shuttle(NebulaCinematic.LOCK).position());
        check(landed.distanceTo(expected) < .002, "Shuttle missed the landing mark");
        REPORT.put("cinematicScale", Map.of("blocksPerMetre", 1, "berth", anchor,
                "shipLengthBlocks", length, "shuttleCentre", landed, "landingErrorMetres", landed.distanceTo(expected),
                "camera", NebulaCinematic.toBlocks(vectorUniform(program, "Eye"))));
    }

    private static Vector3f vectorUniform(int program, String name) {
        int location = GL20.glGetUniformLocation(program, name);
        check(location >= 0, "Missing camera or pose uniform " + name);
        float[] value = new float[3];
        GL20.glGetUniformfv(program, location, value);
        return new Vector3f(value);
    }

    private static double renderedCameraDistance() {
        int program = NebulaDemo.shader().require().getId();
        float[] eye = new float[3], craft = new float[3];
        GL20.glGetUniformfv(program, GL20.glGetUniformLocation(program, "Eye"), eye);
        GL20.glGetUniformfv(program, GL20.glGetUniformLocation(program, "CraftPosition"), craft);
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += Math.pow(eye[i] - craft[i], 2);
        return Math.sqrt(sum);
    }

    private static int captureFps() {
        int fps = Integer.getInteger("kasuga.nebula.captureFps", 30);
        check(fps > 0, "Capture frame rate must be positive");
        return fps;
    }

    private static void closeVideo() throws Exception {
        if (video == null) return;
        video.close(); video = null;
        check(encoder.waitFor(90, TimeUnit.SECONDS) && encoder.exitValue() == 0, "Video encoder failed");
        encoder = null;
        REPORT.put("videoFrames", recorded);
        REPORT.put("recordSimulatedSeconds",NebulaDemo.simulation().time(1)-recordTimeStart);
        REPORT.put("recordLightningCount",NebulaDemo.simulation().emitted()-recordEmittedStart);
    }

    private static Path directory() { return Path.of(System.getProperty("kasuga.nebula.output", "debug/nebula-sim")); }
    private static void check(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }

    private static void finish(Throwable failure) {
        if (finished) return;
        finished = true;
        try {
            closeVideo();
            int total = Integer.getInteger("kasuga.nebula.recordFrames", 0);
            if (total > 0) REPORT.put("renderProgressPercent", recorded * 100 / total);
            REPORT.put("passed", failure == null);
            if (failure != null) REPORT.put("failure", failure.toString());
            REPORT.put("stage", stage);
            Files.createDirectories(directory());
            Files.writeString(directory().resolve("report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        } catch (Exception outputFailure) { LogUtils.getLogger().error("NEBULA_REPORT_FAILED", outputFailure); }
        NebulaDemo.stop();
        if (failure == null) LogUtils.getLogger().info("NEBULA_SMOKE_PASS {}", REPORT);
        else LogUtils.getLogger().error("NEBULA_SMOKE_FAIL stage=" + stage, failure);
        Minecraft.getInstance().stop();
    }
}
