package cn.kycraft.lattice.rendering.output.camera;

/** Lifecycle shared by camera render runtimes and their owned output subscriptions. */
public enum CameraState {
    /** Camera can produce frames. */
    READY,
    /** Production is suspended without releasing the camera. */
    PAUSED,
    /** A runtime failure ended production and was recorded. */
    FAILED,
    /** The camera was closed and cannot resume. */
    CLOSED
}
