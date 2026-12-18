package cn.kycraft.lattice.rendering.output;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Immutable world-space camera pose and framebuffer projection.
 *
 * @param x world x coordinate in blocks
 * @param y world y coordinate in blocks
 * @param z world z coordinate in blocks
 * @param yaw Minecraft yaw in degrees
 * @param pitch Minecraft pitch in degrees
 * @param roll Minecraft roll in degrees
 * @param verticalFov vertical field of view in degrees
 * @param width framebuffer width in pixels
 * @param height framebuffer height in pixels
 */
public record WorldCameraView(double x, double y, double z, float yaw, float pitch, float roll,
                              float verticalFov, int width, int height) {
    /**
     * Creates a finite camera pose with a valid projection and output size.
     *
     * @param x camera x coordinate in blocks
     * @param y camera y coordinate in blocks
     * @param z camera z coordinate in blocks
     * @param yaw Minecraft yaw in degrees
     * @param pitch Minecraft pitch in degrees
     * @param roll Minecraft roll in degrees
     * @param verticalFov vertical field of view in degrees, strictly between zero and 180
     * @param width positive framebuffer width in pixels
     * @param height positive framebuffer height in pixels
     * @throws IllegalArgumentException if a pose value is not finite or the projection is invalid
     */
    public WorldCameraView {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(roll))
            throw new IllegalArgumentException("Camera pose must be finite");
        if (!Float.isFinite(verticalFov) || verticalFov <= 0 || verticalFov >= 180)
            throw new IllegalArgumentException("Vertical FOV must be between 0 and 180 degrees");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Camera size must be positive");
    }

    /**
     * Returns the framebuffer width divided by its height.
     */
    public float aspectRatio() { return (float) width / height; }

    /**
     * Writes the Minecraft look direction, derived from yaw and pitch. Roll does not change this vector.
     *
     * @param out destination vector overwritten by this operation
     * @return {@code out}
     */
    public Vector3f forward(Vector3f out) {
        double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
        return out.set((float) (-Math.sin(yawRadians) * Math.cos(pitchRadians)),
                (float) -Math.sin(pitchRadians), (float) (Math.cos(yawRadians) * Math.cos(pitchRadians)));
    }

    /**
     * Writes the camera-to-world transform, including Minecraft Euler roll, in the view's coordinate frame.
     *
     * @param out destination matrix overwritten by this operation
     * @return {@code out}
     */
    public Matrix4f inverseView(Matrix4f out) {
        var eye = new Vector3f((float) x, (float) y, (float) z);
        return out.identity().lookAt(eye, forward(new Vector3f()).add(eye), new Vector3f(0, 1, 0))
                .rotateLocalZ((float) Math.toRadians(roll)).invert();
    }

    /**
     * Writes a perspective projection using the vertical field of view and framebuffer aspect ratio.
     *
     * @param near positive near clip distance in the view's units
     * @param far far clip distance, greater than the near distance
     * @param out destination matrix overwritten by this operation
     * @return {@code out}
     * @throws IllegalArgumentException if either clip distance is not finite or the interval is invalid
     */
    public Matrix4f projection(float near, float far, Matrix4f out) {
        if (!Float.isFinite(near) || !Float.isFinite(far) || near <= 0 || far <= near)
            throw new IllegalArgumentException("Projection requires finite 0 < near < far");
        return out.identity().perspective((float) Math.toRadians(verticalFov), aspectRatio(), near, far);
    }

    /**
     * Replaces position without changing rotation, projection or framebuffer size.
     *
     * @param x world x coordinate in blocks
     * @param y world y coordinate in blocks
     * @param z world z coordinate in blocks
     * @return the updated view
     */
    public WorldCameraView withPosition(double x, double y, double z) {
        return new WorldCameraView(x, y, z, yaw, pitch, roll, verticalFov, width, height);
    }

    /**
     * Translates along the world axes without rotating the offset.
     *
     * @param dx world x offset in blocks
     * @param dy world y offset in blocks
     * @param dz world z offset in blocks
     * @return the translated view
     */
    public WorldCameraView moveBy(double dx, double dy, double dz) {
        return withPosition(x + dx, y + dy, z + dz);
    }

    /**
     * Replaces rotation using Minecraft's Euler angle convention.
     *
     * @param yaw new yaw in degrees
     * @param pitch new pitch in degrees
     * @param roll new roll in degrees
     * @return the updated view with the same position and projection
     */
    public WorldCameraView withRotation(float yaw, float pitch, float roll) {
        return new WorldCameraView(x, y, z, yaw, pitch, roll, verticalFov, width, height);
    }

    /**
     * Adds offsets to the three Euler angles, rather than composing rotation matrices.
     *
     * @param yaw yaw change in degrees
     * @param pitch pitch change in degrees
     * @param roll roll change in degrees
     * @return the updated view with the same position and projection
     */
    public WorldCameraView rotateBy(float yaw, float pitch, float roll) {
        return withRotation(this.yaw + yaw, this.pitch + pitch, this.roll + roll);
    }

    /**
     * Changes the vertical field of view while retaining pose and output size.
     *
     * @param degrees new vertical angle in degrees, strictly between zero and 180
     * @return the updated view
     */
    public WorldCameraView withVerticalFov(float degrees) {
        return new WorldCameraView(x, y, z, yaw, pitch, roll, degrees, width, height);
    }

    /**
     * Applies optical magnification without moving the camera or resizing the framebuffer.
     * For example, two doubles projected size and one-half halves it, within the representable field-of-view range.
     *
     * @param factor finite positive magnification
     * @return the updated view
     * @throws IllegalArgumentException if the magnification is not finite or not positive
     */
    public WorldCameraView zoom(double factor) {
        if (!Double.isFinite(factor) || factor <= 0)
            throw new IllegalArgumentException("Zoom must be finite and positive");
        float fov = (float) Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(verticalFov) / 2) / factor));
        return withVerticalFov(Math.clamp(fov, Math.nextUp(0f), Math.nextDown(180f)));
    }
}
