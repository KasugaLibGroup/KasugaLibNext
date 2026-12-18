package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.Objects;
import java.util.function.Supplier;

/** Immutable camera creation data. Entity and player adapters belong to the host, not render-core. */
public sealed interface CameraSource permits CameraSource.Player, CameraSource.Free, CameraSource.Fixed {
    /**
     * Returns the kind of camera created from this source.
     */
    CameraType type();

    /** Supplies the host's player camera view for a render sample. */
    @FunctionalInterface interface ViewProvider {
        /**
         * Samples the current view at the host's interpolation fraction.
         *
         * @param partialTick host-provided interpolation fraction
         * @return the non-null world-space camera view
         */
        WorldCameraView sample(float partialTick);
    }

    /**
     * Camera driven by the host's player-view sampler.
     *
     * @param provider host player-view provider
     */
    record Player(ViewProvider provider) implements CameraSource {
        /**
         * Binds a non-null player-view provider without sampling it.
         *
         * @param provider host player-view provider
         */
        public Player { Objects.requireNonNull(provider); }
        /** {@inheritDoc} */
        public CameraType type() { return CameraType.PLAYER; }
    }
    /**
     * Camera driven by an independent view supplier.
     *
     * @param provider supplier of the free camera pose and projection
     */
    record Free(Supplier<WorldCameraView> provider) implements CameraSource {
        /**
         * Binds a non-null view supplier without sampling it.
         *
         * @param provider free camera view supplier
         */
        public Free { Objects.requireNonNull(provider); }
        /** {@inheritDoc} */
        public CameraType type() { return CameraType.FREE; }
    }
    /**
     * Camera whose view follows a host-neutral target using explicit projection and offsets.
     *
     * @param target camera follow target
     * @param projection vertical field of view and output dimensions
     * @param follow world-space offsets and rotation policy
     */
    record Fixed(CameraTarget target, CameraProjection projection, CameraFollowSettings follow) implements CameraSource {
        /**
         * Binds target, projection and offsets without sampling the target.
         *
         * @param target non-null target
         * @param projection non-null projection
         * @param follow non-null follow settings
         */
        public Fixed { Objects.requireNonNull(target); Objects.requireNonNull(projection); Objects.requireNonNull(follow); }
        /** {@inheritDoc} */
        public CameraType type() { return CameraType.FIXED; }
    }
}
