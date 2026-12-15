package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-only, non-cancellable observation on the NeoForge game bus. One event per forwarded
 * button press inside a rendered image, including valid rays which miss all targets.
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

    public CameraHandle camera() { return camera; }
    /** GLFW button index, not the action code. */
    public int button() { return button; }
    public GodViewPickResult result() { return result; }

    GodViewClickEvent post() { return NeoForge.EVENT_BUS.post(this); }
}
