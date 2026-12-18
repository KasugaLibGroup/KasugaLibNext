package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-only, non-cancellable observation on the NeoForge game bus. One event per forwarded
 * button press inside a rendered image, including valid rays which miss all targets.
 * Embedded clicks post synchronously on the render thread. Native preview clicks
 * dispatch on that thread outside the GLFW callback.
 */
public final class GodViewClickEvent extends Event {
    private final CameraHandle camera;
    private final int button;
    private final GodViewPickResult result;

    GodViewClickEvent(CameraHandle camera, int button, GodViewPickResult result) {
        this.camera = camera;
        this.button = button;
        this.result = result;
    }

    /**
     * @return the detached camera or preview that forwarded the press
     */
    public CameraHandle camera() { return camera; }
    /** GLFW button index, not the action code. */
    public int button() { return button; }
    /**
     * @return the associated ray result, which may represent a miss
     */
    public GodViewPickResult result() { return result; }

    GodViewClickEvent post() { return NeoForge.EVENT_BUS.post(this); }
}
