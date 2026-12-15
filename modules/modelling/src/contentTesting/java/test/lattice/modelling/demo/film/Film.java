package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * One recorded scene for the website cinematics.
 *
 * <p>A film owns its disposable dimension, the block layout that build creates, the runtime
 * decoration (lights, weather, clouds) and the camera path. Everything else — stage lifecycle,
 * frame clock, shader pack selection, encoding — belongs to {@link FilmDirector}.</p>
 */
public interface Film {
    /** Stable id used by the command, the file name and the recording queue. */
    String id();

    /** Display name written to the log summary. */
    String title();

    ResourceKey<Level> dimension();

    Vec3 entry();

    float entryYaw();

    float entryPitch();

    int fps();

    int width();

    int height();

    int renderDistance();

    /** Seconds to record; the shot path ends at this time. */
    double seconds();

    /** Pose for one recorded frame. The default reads the authored path. */
    default WorldCameraView pose(double seconds, int width, int height) {
        return shots().sample(seconds, width, height);
    }

    /** Authored path used by {@link #pose} unless the film drives its own follow camera. */
    FilmShot shots();

    /** Reversible block layout for the film's disposable dimension. Runs on the server thread. */
    void build(MinecraftStage stage);

    /** Client-side gate that waits until the built geometry is uploaded before recording starts. */
    SceneWarmup warmup(ClientLevel level);

    /**
     * Client-side decoration once the stage geometry is warm: lights, weather, clouds, moving props.
     * Runs on the render thread. The returned decorator is updated per recorded frame and closed
     * when the film ends.
     */
    Decorator decorate(ClientLevel level);

    /** Runtime decoration with a per-frame hook for props and particle seeding. */
    interface Decorator extends AutoCloseable {
        /** Called once per recorded frame with the film time in seconds. */
        void frame(double seconds);

        /** Called before entities draw in the recording camera's streamed world. */
        default void cameraLevel(ClientLevel level) {}

        @Override
        default void close() {
        }
    }

    /** A decorator that only owns disposable handles. */
    abstract class BaseDecorator implements Decorator {
        private boolean closed;

        protected abstract void release();

        @Override
        public final void close() {
            if (closed) return;
            closed = true;
            release();
        }

        protected final boolean closed() {
            return closed;
        }
    }
}
