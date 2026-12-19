package cn.kycraft.lattice.rendering.output.camera;

/** Camera behavior, independent of its output lifecycle. */
public enum CameraType {
    /** Samples the host's player view. */
    PLAYER,
    /** Uses an independently supplied or animated view. */
    FREE,
    /** Follows a target with configured offsets and projection. */
    FIXED
}
