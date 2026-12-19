package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.Map;

/**
 * Immutable camera-channel sample. Missing channels keep the live view's values.
 *
 * @param channels sampled values keyed by channel; position is in blocks, angles in degrees,
 *                 and zoom is a magnification factor
 */
public record CameraPose(Map<CameraAnimationClip.Channel, Double> channels) {
    /**
     * Takes an immutable copy of non-null channel keys and values. Numeric pose validation
     * happens when applying the sample to a view, not when copying the map.
     *
     * @param channels channel values to copy
     */
    public CameraPose { channels = Map.copyOf(channels); }

    /**
     * Replaces only the position and angle components present in this sample. A zoom channel
     * magnifies the base vertical field of view without changing framebuffer dimensions.
     *
     * @param base live camera view used for missing channels and output dimensions
     * @return view with the sampled channels applied
     * @throws IllegalArgumentException if the combined pose is not finite or zoom is invalid
     */
    public WorldCameraView apply(WorldCameraView base) {
        double x = base.x(), y = base.y(), z = base.z(), zoom = 1;
        float yaw = base.yaw(), pitch = base.pitch(), roll = base.roll();
        for (var entry : channels.entrySet()) {
            double value = entry.getValue();
            switch (entry.getKey()) {
                case X -> x = value;
                case Y -> y = value;
                case Z -> z = value;
                case YAW -> yaw = (float) value;
                case PITCH -> pitch = (float) value;
                case ROLL -> roll = (float) value;
                case ZOOM -> zoom = value;
            }
        }
        var view = new WorldCameraView(x, y, z, yaw, pitch, roll, base.verticalFov(), base.width(), base.height());
        return zoom == 1 ? view : view.zoom(zoom);
    }
}
