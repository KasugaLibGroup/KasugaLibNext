package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

/**
 * Vertical field of view in degrees and framebuffer dimensions.
 *
 * @param verticalFov vertical field of view in degrees
 * @param width framebuffer width in pixels
 * @param height framebuffer height in pixels
 */
public record CameraProjection(float verticalFov, int width, int height) {
    /**
     * Validates a vertical field of view and output size.
     *
     * @param verticalFov finite vertical angle in degrees, strictly between zero and 180
     * @param width positive framebuffer width in pixels
     * @param height positive framebuffer height in pixels
     * @throws IllegalArgumentException if the angle or dimensions are outside these bounds
     */
    public CameraProjection {
        if (!Float.isFinite(verticalFov) || verticalFov <= 0 || verticalFov >= 180)
            throw new IllegalArgumentException("Vertical FOV must be between 0 and 180 degrees");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Camera size must be positive");
    }

    /**
     * Extracts a view's vertical field of view and dimensions, excluding its pose.
     *
     * @param view camera view to read
     * @return projection matching the view
     */
    public static CameraProjection from(WorldCameraView view) {
        return new CameraProjection(view.verticalFov(), view.width(), view.height());
    }

    /**
     * Changes vertical field of view without resizing the framebuffer.
     *
     * @param degrees new vertical angle in degrees
     * @return projection with the new field of view
     */
    public CameraProjection withVerticalFov(float degrees) { return new CameraProjection(degrees, width, height); }
    /**
     * Applies optical magnification, preserving the framebuffer dimensions.
     *
     * @param factor finite positive magnification; two doubles projected size
     * @return the projection with adjusted field of view
     * @throws IllegalArgumentException if the magnification is not finite or is not positive
     */
    public CameraProjection zoom(double factor) {
        return from(new WorldCameraView(0, 0, 0, 0, 0, 0, verticalFov, width, height).zoom(factor));
    }
    /**
     * Applies field of view and dimensions without changing the supplied pose.
     *
     * @param view camera view whose position and angles are kept
     * @return view with this projection
     */
    public WorldCameraView apply(WorldCameraView view) {
        return new WorldCameraView(view.x(), view.y(), view.z(), view.yaw(), view.pitch(), view.roll(), verticalFov, width, height);
    }
}
