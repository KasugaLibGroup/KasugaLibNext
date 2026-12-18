package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Frame-clocked ffmpeg sink for one film. Every call happens on the render thread; the encoder
 * consumes a raw RGBA pipe, so the recorded file is exactly the frames this process rendered.
 */
public final class FilmRecorder implements AutoCloseable {
    private final Process encoder;
    private final OutputStream video;
    private final Path target;
    private final int width;
    private final int height;

    private FilmRecorder(Process encoder, Path target, int width, int height) {
        this.encoder = encoder;
        this.video = encoder.getOutputStream();
        this.target = target;
        this.width = width;
        this.height = height;
    }

    public static FilmRecorder open(Path target, int width, int height, int fps, String ffmpeg) throws IOException {
        if ((width & 1) != 0 || (height & 1) != 0) {
            throw new IOException("Film capture requires even dimensions, got " + width + "x" + height);
        }
        if (fps <= 0) throw new IOException("Film frame rate must be positive");
        Path absolute = target.toAbsolutePath();
        Files.createDirectories(absolute.getParent());
        Process process = new ProcessBuilder(ffmpeg,
                "-nostdin", "-y", "-loglevel", "error",
                "-f", "rawvideo", "-pixel_format", "rgba",
                "-video_size", width + "x" + height,
                "-framerate", Integer.toString(fps), "-i", "pipe:0",
                "-an", "-c:v", "libx264", "-preset", "slow", "-crf", "16", "-pix_fmt", "yuv420p",
                "-movflags", "+faststart", absolute.toString())
                .redirectError(absolute.resolveSibling(absolute.getFileName() + ".ffmpeg.log").toFile())
                .start();
        return new FilmRecorder(process, absolute, width, height);
    }

    public Path target() {
        return target;
    }

    /** Reads back one delivered frame and hands it to the encoder without scaling or cropping. */
    public void write(FrameTexture texture) throws IOException {
        if (texture.width() != width || texture.height() != height) {
            throw new IOException("Film frame size changed from " + width + "x" + height
                    + " to " + texture.width() + "x" + texture.height());
        }
        video.write(RgbaReadback.copy(texture));
    }

    @Override
    public void close() throws IOException {
        try {
            video.close();
        } catch (IOException ignored) {
            // The encoder may already be gone; the exit status below is the real signal.
        }
        try {
            if (!encoder.waitFor(120, TimeUnit.SECONDS)) {
                encoder.destroyForcibly();
                throw new IOException("ffmpeg timed out writing " + target);
            }
            if (encoder.exitValue() != 0) {
                throw new IOException("ffmpeg failed writing " + target);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }
    }
}
