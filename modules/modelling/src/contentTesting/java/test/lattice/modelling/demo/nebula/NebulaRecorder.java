package test.lattice.modelling.demo.nebula;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Fixed-step Minecraft capture. Only a frame accepted by the encoder advances the scene. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class NebulaRecorder {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int TOTAL = Integer.getInteger("lattice.nebula.recordFrames", 0);
    private static final int FIRST = Integer.getInteger("lattice.nebula.firstFrame", 0);
    private static final int FPS = Integer.getInteger("lattice.nebula.captureFps", 30);
    private static final Path OUTPUT = Path.of(System.getProperty("lattice.nebula.output", "debug/nebula-sim"));
    private static final long START = System.nanoTime();
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(Long.getLong("lattice.nebula.timeoutSeconds", 600L));
    private static final Map<String, Object> REPORT = new LinkedHashMap<>();
    private static boolean backupRequested, prepared, presented, finished;
    private static int width, height, recorded;
    private static long lastProgress;
    private static Process encoder;
    private static OutputStream video;

    private NebulaRecorder() {}

    static boolean enabled() { return TOTAL > 0; }

    static void presented() {
        if (prepared) presented = true;
    }

    private static void backUpIsolatedCopy(Minecraft mc, BackupConfirmScreen screen) throws IOException {
        if (!Boolean.getBoolean("lattice.nebula.copiedWorld") || backupRequested) return;
        if (!screen.getTitle().equals(Component.translatable("selectWorld.backupQuestion.experimental"))) return;
        Path client = OUTPUT.toRealPath().resolve("client");
        Path copy = client.resolve("saves/nebula-sim/level.dat");
        if (!mc.gameDirectory.toPath().toRealPath().equals(client) || !copy.toRealPath().equals(copy)) return;
        Component backup = Component.translatable("selectWorld.backupJoinConfirmButton");
        for (GuiEventListener child : screen.children()) {
            if (child instanceof Button button && button.active && button.getMessage().equals(backup)) {
                backupRequested = true;
                button.onPress();
                return;
            }
        }
    }

    @SubscribeEvent
    public static void after(RenderFrameEvent.Post event) {
        if (!enabled() || finished) return;
        boolean ready = presented;
        presented = false;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() - START >= TIMEOUT) {
                throw new IOException("Recording timed out after " + recorded + " frames");
            }
            if (mc.getOverlay() != null) return;
            if (!prepared && mc.screen instanceof BackupConfirmScreen screen) {
                backUpIsolatedCopy(mc, screen);
                return;
            }
            if (mc.player == null || !NebulaDemo.active() || !(mc.screen instanceof NebulaScreen)) {
                if (prepared) throw new IOException("Nebula closed during recording");
                return;
            }
            RenderTarget target = mc.getMainRenderTarget();
            if (!prepared) {
                prepare(target);
                return; // Draw the first sample at the requested framebuffer size before reading it.
            }
            if (!ready) return;
            record(target);
            if (recorded < TOTAL) {
                NebulaDemo.simulation().captureFrame(FPS);
                return;
            }
            LOG.info("NEBULA_STAGE encoding");
            video.close();
            if (!encoder.waitFor(90, TimeUnit.SECONDS) || encoder.exitValue() != 0) {
                throw new IOException("FFmpeg did not finish successfully. See ffmpeg.log");
            }
        } catch (Exception failure) {
            finish(failure);
            return;
        }
        finish(null);
    }

    private static void prepare(RenderTarget target) throws IOException {
        if (FPS <= 0 || FIRST < 0) throw new IllegalArgumentException("Invalid capture frame rate or offset");
        LOG.info("NEBULA_STAGE preparing");
        String renderer = GL11.glGetString(GL11.GL_RENDERER);
        LOG.info("NEBULA_RENDERER {}", renderer);
        REPORT.put("renderer", renderer);
        width = Integer.getInteger("lattice.nebula.captureWidth", target.width);
        height = Integer.getInteger("lattice.nebula.captureHeight", target.height);
        if (width == 0) width = target.width;
        if (height == 0) height = target.height;
        if (target.width != width || target.height != height) target.resize(width, height, Minecraft.ON_OSX);

        NebulaSimulation simulation = NebulaDemo.simulation();
        simulation.reset(NebulaCinematic.enabled());
        // Replay the same simulation history for a pickup without drawing the skipped frames.
        for (int i = 0; i < FIRST; i++) simulation.captureFrame(FPS);
        REPORT.put("cinematic", simulation.cinematic());
        REPORT.put("firstFrame", FIRST);
        REPORT.put("captureWidth", width);
        REPORT.put("captureHeight", height);
        REPORT.put("captureFps", FPS);
        Files.createDirectories(OUTPUT);
        prepared = true;
    }

    private static void record(RenderTarget target) throws IOException {
        if (target.width != width || target.height != height) throw new IOException("Video framebuffer changed size");
        if (encoder == null) {
            LOG.info("NEBULA_STAGE rendering");
            encoder = new ProcessBuilder("ffmpeg", "-y", "-f", "rawvideo", "-pixel_format", "rgba", "-video_size",
                    width + "x" + height, "-framerate", Integer.toString(FPS), "-i", "pipe:0",
                    "-vf", "scale=out_color_matrix=bt709", "-colorspace", "bt709", "-color_primaries", "bt709",
                    "-color_trc", "bt709", "-c:v", "libx264", "-preset", "fast", "-crf", "16", "-pix_fmt", "yuv420p",
                    OUTPUT.resolve("nebula-sim.mp4").toString())
                    .redirectError(OUTPUT.resolve("ffmpeg.log").toFile()).start();
            video = encoder.getOutputStream();
        }
        byte[] rgba = RgbaReadback.copy(new FrameTexture(target.frameBufferId, target.getColorTextureId(), width, height));
        video.write(rgba);
        if (NebulaDemo.simulation().cinematic()) {
            for (Still still : STILLS) {
                if (FIRST + recorded == Math.round(still.seconds() * FPS)) save(still.name(), rgba);
            }
        }
        recorded++;
        long now = System.nanoTime();
        if (recorded == 1 || recorded == TOTAL || now - lastProgress >= 1_000_000_000L) {
            lastProgress = now;
            LOG.info("NEBULA_RENDER_PROGRESS {}% ({}/{})", recorded * 100 / TOTAL, recorded, TOTAL);
        }
    }

    private static void save(String name, byte[] rgba) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int k = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++, k += 4) {
                image.setRGB(x, y, (rgba[k] & 255) << 16 | (rgba[k + 1] & 255) << 8 | (rgba[k + 2] & 255));
            }
        }
        ImageIO.write(image, "PNG", OUTPUT.resolve(name + ".png").toFile());
    }

    private static void finish(Exception failure) {
        finished = true;
        if (failure != null) {
            if (encoder != null && encoder.isAlive()) encoder.destroyForcibly();
            LOG.error("Nebula recording failed", failure);
            REPORT.put("failure", failure.toString());
        }
        REPORT.put("videoFrames", recorded);
        try {
            Files.createDirectories(OUTPUT);
            Files.writeString(OUTPUT.resolve("report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(REPORT));
        } catch (IOException outputFailure) {
            LOG.error("Could not write the recording report", outputFailure);
        } finally {
            NebulaDemo.stop();
            Minecraft.getInstance().stop();
        }
    }

    private record Still(float seconds, String name) {}
    private static final List<Still> STILLS = List.of(
            new Still(6f, "01-terminal"),
            new Still(19.5f, "02-launch"),
            new Still(31.5f, "02a-rendezvous"),
            new Still(34.5f, "02b-stern"),
            new Still(NebulaCinematic.HULL_PASS, "02c-skimming"),
            new Still(40f, "03-registry"),
            new Still(46f, "04-bridge"),
            new Still(50.8f, "04a-deflector"),
            new Still(53.1f, "04b-collector"),
            new Still(56.6f, "04c-pylon"),
            new Still(63.6f, "05-approach"),
            new Still(67.5f, "05a-deck"),
            new Still(71.5f, "05b-landing"),
            new Still(76.7f, "06-impulse"),
            new Still(82.5f, "07-port"),
            new Still(85.8f, "07a-profile"),
            new Still(87.8f, "07b-flight"),
            new Still(90.5f, "07c-closed"),
            new Still(91.5f, "07d-deploy"),
            new Still(92f, "08-charge"),
            new Still(NebulaCinematic.IGNITION + .12f, "09-stretch"),
            new Still(94.2f, "10-warp"),
            new Still(95.1f, "11-wake"),
            new Still(99f, "12-cruise"));
}
