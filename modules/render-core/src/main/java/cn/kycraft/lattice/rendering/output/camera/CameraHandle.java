package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.Optional;
import java.util.Objects;
import java.util.function.Supplier;

/** Owns a camera producer and its primary output; all operations belong to the render thread. */
public interface CameraHandle extends AutoCloseable {
    /**
     * Returns the identifier of the view owned by this camera.
     */
    String viewId();
    /**
     * Returns the camera behavior independently of its lifecycle state. The default is free camera.
     */
    default CameraType type() { return CameraType.FREE; }
    /**
     * Returns the lifecycle state. Implementations can detect a detached producer or output while checking it.
     */
    CameraState state();
    /**
     * Returns the recorded camera failure, or an empty optional when none has been recorded.
     */
    Optional<Throwable> failure();
    /** Pose at the current animation tick. */
    WorldCameraView pose();
    /**
     * Returns the player for the free camera's animation.
     *
     * @throws UnsupportedOperationException if this camera does not support animation
     */
    CameraAnimationPlayer animation();
    /** Empty for a player view, whose rendering configuration belongs to the host. */
    default Optional<CameraRenderSettings> renderSettings() { return Optional.empty(); }
    /**
     * Replaces per-camera rendering settings without writing the host's options.
     *
     * @param settings new per-camera settings
     * @throws UnsupportedOperationException if rendering settings are not controlled by this camera
     */
    default void updateRenderSettings(CameraRenderSettings settings) {
        throw new UnsupportedOperationException("This camera uses host render settings");
    }
    /** Free and fixed cameras can change their projection without changing the follow target. */
    default void setProjection(CameraProjection projection) { updatePose(Objects.requireNonNull(projection).apply(pose())); }
    /**
     * Returns the fixed camera's follow target, or an empty optional when there is no follow target.
     */
    default Optional<CameraTarget> followTarget() { return Optional.empty(); }
    /**
     * Returns world-space offsets and rotation policy for a fixed camera.
     *
     * @throws UnsupportedOperationException if this camera does not support following
     */
    default CameraFollowSettings followSettings() { throw new UnsupportedOperationException("Camera is not fixed"); }
    /**
     * Replaces the fixed camera's target while retaining its follow settings and projection.
     *
     * @param target new target
     * @throws UnsupportedOperationException if this camera does not support following
     */
    default void follow(CameraTarget target) { throw new UnsupportedOperationException("Camera is not fixed"); }
    /**
     * Changes offsets and rotation policy without replacing the fixed target.
     *
     * @param settings new follow settings
     * @throws UnsupportedOperationException if this camera does not support following
     */
    default void updateFollowSettings(CameraFollowSettings settings) { throw new UnsupportedOperationException("Camera is not fixed"); }
    /**
     * Replaces the free camera's live pose provider and stops its active animation.
     *
     * @param pose provider returning a non-null view
     * @throws UnsupportedOperationException if this camera does not support direct pose edits
     */
    void updatePose(Supplier<WorldCameraView> pose);
    /**
     * Replaces the pose provider with a constant view and stops active animation.
     *
     * @param pose non-null view to retain
     */
    default void updatePose(WorldCameraView pose) { Objects.requireNonNull(pose); updatePose(() -> pose); }
    /** Direct edits capture the current animated pose and replace the provider, stopping its animation. */
    default void moveTo(double x, double y, double z) { updatePose(pose().withPosition(x, y, z)); }
    /**
     * Captures the current pose and offsets its location along the world axes.
     *
     * @param x world x offset in blocks
     * @param y world y offset in blocks
     * @param z world z offset in blocks
     */
    default void moveBy(double x, double y, double z) { updatePose(pose().moveBy(x, y, z)); }
    /**
     * Captures the current pose and replaces its Minecraft Euler angles.
     *
     * @param yaw yaw in degrees
     * @param pitch pitch in degrees
     * @param roll roll in degrees
     */
    default void rotateTo(float yaw, float pitch, float roll) { updatePose(pose().withRotation(yaw, pitch, roll)); }
    /**
     * Captures the current pose and adds offsets to its Minecraft Euler angles.
     *
     * @param yaw yaw change in degrees
     * @param pitch pitch change in degrees
     * @param roll roll change in degrees
     */
    default void rotateBy(float yaw, float pitch, float roll) { updatePose(pose().rotateBy(yaw, pitch, roll)); }
    /**
     * Changes the vertical field of view without resizing the framebuffer.
     *
     * @param degrees vertical angle in degrees, strictly between zero and 180
     */
    default void setVerticalFov(float degrees) { setProjection(CameraProjection.from(pose()).withVerticalFov(degrees)); }
    /**
     * Applies optical magnification without moving the camera or resizing the framebuffer.
     *
     * @param factor finite positive magnification relative to the current field of view
     */
    default void zoom(double factor) { setProjection(CameraProjection.from(pose()).zoom(factor)); }
    /** Suspend just the primary output. Animation and other subscribers continue. */
    default void setOutputEnabled(boolean enabled) {
        throw new UnsupportedOperationException("This camera has no detachable output");
    }
    /**
     * Suspends camera production without closing the camera or output.
     */
    void pause();
    /**
     * Re-enables production for a camera that has not failed or closed.
     */
    void resume();
    /**
     * Closes the camera and releases its owned producer and output.
     *
     * @throws Exception if releasing a resource fails
     */
    @Override void close() throws Exception;
}
