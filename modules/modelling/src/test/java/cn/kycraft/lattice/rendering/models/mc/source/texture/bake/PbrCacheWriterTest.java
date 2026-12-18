package cn.kycraft.lattice.rendering.models.mc.source.texture.bake;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PbrCacheWriterTest {
    @TempDir Path root;

    @Test void publishesCompletePairsAndDrainsBeforeClose() throws Exception {
        Path directory = Files.createDirectory(root.resolve("entry"));
        Files.writeString(directory.resolve("normal.png"), "truncated");
        BufferedImage normal = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        BufferedImage specular = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        normal.setRGB(2, 3, 0xff112233);
        specular.setRGB(2, 3, 0xff554433);
        PbrBakeResult result = new PbrBakeResult(normal, specular);
        AtomicLong time = new AtomicLong();
        try (PbrCacheWriter writer = new PbrCacheWriter(time)) {
            writer.enqueue(directory, result);
            writer.flush();
            assertNull(writer.pending(directory));
            assertTrue(time.get() > 0);
            assertEquals(0xff112233, ImageIO.read(directory.resolve("normal.png").toFile()).getRGB(2, 3));
            assertEquals(0xff554433, ImageIO.read(directory.resolve("specular.png").toFile()).getRGB(2, 3));
            writer.enqueue(root.resolve("second"), result);
        }
        assertTrue(Files.isRegularFile(root.resolve("second/specular.png")));
        try (Stream<Path> files = Files.list(root)) {
            assertEquals(2, files.count());
        }
    }
    @Test void keepsAValidConcurrentEntryAndReplacesAnIncompletePair() throws Exception {
        Path directory = root.resolve("entry");
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        BufferedImage normal = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        BufferedImage specular = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        normal.setRGB(0, 0, 0xff123456);
        specular.setRGB(0, 0, 0xff654321);
        PbrBakeResult original = new PbrBakeResult(normal, specular);
        PbrCacheWriter.publish(directory, original);

        BufferedImage competingNormal = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        BufferedImage competingSpecular = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        competingNormal.setRGB(0, 0, 0xffaabbcc);
        competingSpecular.setRGB(0, 0, 0xffccbbaa);
        PbrCacheWriter.publish(directory, new PbrBakeResult(competingNormal, competingSpecular));
        assertEquals(0xff123456, ImageIO.read(directory.resolve("normal.png").toFile()).getRGB(0, 0));
        assertNotNull(PbrCacheWriter.read(directory, source));

        Files.delete(directory.resolve("specular.png"));
        PbrCacheWriter.publish(directory, new PbrBakeResult(competingNormal, competingSpecular));
        assertEquals(0xffaabbcc, ImageIO.read(directory.resolve("normal.png").toFile()).getRGB(0, 0));
        assertEquals(0xffccbbaa, ImageIO.read(directory.resolve("specular.png").toFile()).getRGB(0, 0));
    }

    @Test void rejectsWrongDimensionsInEitherMap() throws Exception {
        Path directory = root.resolve("entry");
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        BufferedImage wrong = new BufferedImage(8, 4, BufferedImage.TYPE_INT_ARGB);
        PbrBakeResult result = new PbrBakeResult(source, source);
        PbrCacheWriter.publish(directory, result);
        for (String file : List.of("normal.png", "specular.png")) {
            ImageIO.write(wrong, "png", directory.resolve(file).toFile());
            assertNull(PbrCacheWriter.read(directory, source));
            PbrCacheWriter.publish(directory, result);
            assertNotNull(PbrCacheWriter.read(directory, source));
        }
    }

    @Test void aDelayedBakeCannotRepopulateAClearedCache() {
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        PbrBakeResult result = new PbrBakeResult(source, source);
        try (PbrCacheWriter writer = new PbrCacheWriter(new AtomicLong());
             PbrCacheWriter.Reservation reservation = writer.reserve(source, Runnable::run).join()) {
            writer.beginClear();
            writer.endClear();
            reservation.enqueue(root.resolve("stale"), result);
            writer.enqueue(root.resolve("fresh"), result);
            writer.flush();
            assertFalse(Files.exists(root.resolve("stale")));
            assertTrue(Files.isRegularFile(root.resolve("fresh/specular.png")));
        }
    }

    @Test void waitingForCapacityDoesNotCrossAClearBoundary() {
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        List<Runnable> waiting = new ArrayList<>();
        List<PbrCacheWriter.Reservation> held = new ArrayList<>();
        try (PbrCacheWriter writer = new PbrCacheWriter(new AtomicLong())) {
            CompletableFuture<PbrCacheWriter.Reservation> pending = writer.reserve(source, waiting::add);
            while (pending.isDone()) {
                held.add(pending.join());
                pending = writer.reserve(source, waiting::add);
            }
            writer.beginClear();
            writer.flush();
            writer.endClear();
            for (PbrCacheWriter.Reservation reservation : held) reservation.close();
            waiting.getFirst().run();
            try (PbrCacheWriter.Reservation delayed = pending.join()) {
                delayed.enqueue(root.resolve("stale"), new PbrBakeResult(source, source));
            }
            writer.flush();
            assertFalse(Files.exists(root.resolve("stale")));
        }
    }

    @Test void clearingInvalidatesReservationsCreatedBeforeTheClear() throws Exception {
        BufferedImage source = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        PbrBakeResult result = new PbrBakeResult(source, source);
        Path directory = root.resolve("entry");
        try (PbrCacheWriter writer = new PbrCacheWriter(new AtomicLong())) {
            PbrCacheWriter.Reservation reservation = writer.reserve(source, Runnable::run).join();
            writer.beginClear();
            try {
                reservation.enqueue(directory, result);
                reservation.close();
                writer.flush();
            } finally {
                writer.endClear();
            }
            assertFalse(Files.exists(directory));
        }
    }

}
