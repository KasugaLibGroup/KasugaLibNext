package cn.kycraft.lattice.rendering.output.camera;

/** Host-neutral follow target. Sample once per rendered view; null means temporarily unavailable. */
@FunctionalInterface
public interface CameraTarget {
    /**
     * Samples the follow target for a rendered view.
     *
     * @param partialTick the host's render interpolation fraction
     * @return the target world-space pose, or {@code null} when temporarily unavailable
     */
    Pose sample(float partialTick);

    /**
     * Target pose in world coordinates.
     *
     * @param x world x coordinate in blocks
     * @param y world y coordinate in blocks
     * @param z world z coordinate in blocks
     * @param yaw Minecraft yaw in degrees
     * @param pitch Minecraft pitch in degrees
     * @param roll Minecraft roll in degrees
     */
    record Pose(double x, double y, double z, float yaw, float pitch, float roll) {
        /**
         * Creates a finite target pose using Minecraft camera angles.
         *
         * @param x world x coordinate in blocks
         * @param y world y coordinate in blocks
         * @param z world z coordinate in blocks
         * @param yaw yaw in degrees
         * @param pitch pitch in degrees
         * @param roll roll in degrees
         * @throws IllegalArgumentException if a coordinate or angle is not finite
         */
        public Pose {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(roll))
                throw new IllegalArgumentException("Target pose must be finite");
        }
    }
}
