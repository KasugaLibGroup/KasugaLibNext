package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWMouseButtonCallback;

import java.util.ArrayDeque;
import java.util.List;

/** Optional input adapter, owned by one preview window. Never hooks the host window or player. */
final class WindowGodViewInput implements AutoCloseable {
    private final MinecraftFrameWindows.WindowCamera camera;
    private final ArrayDeque<GodViewClickEvent> clicks = new ArrayDeque<>();
    private final GLFWMouseButtonCallback callback;
    private List<AABB> outline = List.of();
    private long until;

    WindowGodViewInput(MinecraftFrameWindows.WindowCamera camera) {
        this.camera = camera;
        callback = GLFWMouseButtonCallback.create((window, button, action, mods) -> {
            if (action != GLFW.GLFW_PRESS) return;
            try {
                // Resolve on press, against the presented pose, but publish outside GLFW dispatch:
                // a listener may close the preview. No picking runs on idle frames or on release.
                camera.pickUnderCursor().ifPresent(result -> {
                    clicks.addLast(new GodViewClickEvent(camera, button, result));
                    outline = result.blockHolder().isEmpty() ? List.of() : MinecraftWorldViews.picking(camera.viewId())
                            .outline(result.blockPos()).move(result.blockPos().getX(), result.blockPos().getY(),
                                    result.blockPos().getZ()).toAabbs();
                    until = System.nanoTime() + 350_000_000L;
                });
            } catch (RuntimeException failure) {
                LogUtils.getLogger().error("Cannot pick in camera {}", camera.viewId(), failure);
            }
        });
        var previous = GLFW.glfwSetMouseButtonCallback(camera.windowHandle(), callback);
        if (previous != null) {
            GLFW.glfwSetMouseButtonCallback(camera.windowHandle(), previous);
            callback.free();
            throw new IllegalStateException("Preview already has a mouse callback; use MinecraftCameras.click()");
        }
    }

    void dispatch() {
        while (!clicks.isEmpty()) clicks.removeFirst().post();
    }

    void highlight(RenderLevelStageEvent event) {
        if (outline.isEmpty()) return;
        if (System.nanoTime() - until >= 0) { outline = List.of(); return; }
        var eye = event.getCamera().getPosition();
        var lines = Minecraft.getInstance().renderBuffers().bufferSource().getBuffer(RenderType.lines());
        // Only draw the cached edges. Vanilla flushes the line batch later in this same level pass.
        for (var box : outline)
            LevelRenderer.renderLineBox(event.getPoseStack(), lines, box.minX - eye.x, box.minY - eye.y,
                    box.minZ - eye.z, box.maxX - eye.x, box.maxY - eye.y, box.maxZ - eye.z, 1f, .85f, .35f, 1f);
    }

    @Override public void close() {
        clicks.clear();
        long handle = camera.windowHandle();
        var installed = GLFW.glfwSetMouseButtonCallback(handle, null);
        if (installed != null && installed.address() != callback.address())
            GLFW.glfwSetMouseButtonCallback(handle, installed);
        callback.free();
    }
}
