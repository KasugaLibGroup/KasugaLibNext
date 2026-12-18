package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

/**
 * Offsets in world coordinates; angles are offsets when following rotation, otherwise absolute.
 *
 * @param offsetX world x offset in blocks
 * @param offsetY world y offset in blocks
 * @param offsetZ world z offset in blocks
 * @param yaw yaw in degrees
 * @param pitch pitch in degrees
 * @param roll roll in degrees
 * @param followRotation whether angles are added to the target's rotation
 */
public record CameraFollowSettings(double offsetX, double offsetY, double offsetZ,
                                   float yaw, float pitch, float roll, boolean followRotation) {
    /**
     * Validates that all offsets and angles are finite.
     *
     * @param offsetX world-space x offset in blocks
     * @param offsetY world-space y offset in blocks
     * @param offsetZ world-space z offset in blocks
     * @param yaw yaw in degrees
     * @param pitch pitch in degrees
     * @param roll roll in degrees
     * @param followRotation whether the angles are added to the target's angles
     * @throws IllegalArgumentException if any numeric input is not finite
     */
    public CameraFollowSettings {
        new CameraTarget.Pose(offsetX, offsetY, offsetZ, yaw, pitch, roll);
    }
    /**
     * Returns zero offsets and angles with target rotation enabled.
     */
    public static CameraFollowSettings defaults() { return new CameraFollowSettings(0, 0, 0, 0, 0, 0, true); }

    /**
     * Adds translation in world space, without rotating the offset. Uses target rotation only
     * when enabled; otherwise the configured angles are absolute.
     *
     * @param target current target pose
     * @param projection output field of view and dimensions
     * @return camera view for the captured target pose
     */
    public WorldCameraView apply(CameraTarget.Pose target, CameraProjection projection) {
        return new WorldCameraView(target.x() + offsetX, target.y() + offsetY, target.z() + offsetZ,
                (followRotation ? target.yaw() : 0) + yaw,
                (followRotation ? target.pitch() : 0) + pitch,
                (followRotation ? target.roll() : 0) + roll,
                projection.verticalFov(), projection.width(), projection.height());
    }
}
