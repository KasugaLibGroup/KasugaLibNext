package cn.kycraft.lattice.scripting.game.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameOutputRouter;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.OutputFrame;
import cn.kycraft.lattice.rendering.output.gl.FramebufferScope;
import cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs;
import cn.kycraft.lattice.scripting.game.ScriptViewport;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class ScriptCameraViewport implements ScriptViewport.Display {
    private static final List<ScriptCameraViewport> ACTIVE = new ArrayList<>();

    private final FrameOutputRouter<FrameTexture>.Registration frames;
    private ScriptViewport.Layout layout;

    private ScriptCameraViewport(String camera, ScriptViewport.Layout layout) {
        this.layout = layout;
        frames = MinecraftFrameOutputs.open(camera, FrameOutputMode.MIRROR, ignored -> {});
        ACTIVE.add(this);
    }

    public static ScriptViewport.Display open(String camera, ScriptViewport.Layout layout) {
        if (MinecraftFrameOutputs.MAIN_VIEW.equals(camera)) throw new IllegalArgumentException("Expected an offscreen camera");
        if (ACTIVE.size() >= 16) throw new IllegalStateException("Too many script viewports");
        return new ScriptCameraViewport(camera, layout);
    }

    @Override public ScriptViewport.Layout layout() { return layout; }
    @Override public void layout(ScriptViewport.Layout next) { layout = next; }

    @Override public void close() {
        ACTIVE.remove(this);
        try { frames.close(); }
        catch (Exception failure) { throw new IllegalStateException("Could not close script viewport", failure); }
    }

    @SubscribeEvent public static void draw(RenderFrameEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (ACTIVE.isEmpty() || client.level == null || client.screen != null || client.getOverlay() != null
                || client.options.hideGui) return;
        RenderTarget target = client.getMainRenderTarget();
        List<ScriptCameraViewport> sorted = new ArrayList<>(ACTIVE);
        sorted.sort(Comparator.comparingInt(view -> view.layout.order()));
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try (FramebufferScope scope = MinecraftFrameOutputs.preserveFramebuffer()) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
            for (ScriptCameraViewport view : sorted) view.blit(target);
        } finally {
            if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }
    }

    private void blit(RenderTarget target) {
        OutputFrame<FrameTexture> frame = frames.latest().orElse(null);
        if (frame == null) return;
        int left = (int) Math.round(layout.x() * target.width);
        int right = (int) Math.round((layout.x() + layout.width()) * target.width);
        int bottom = (int) Math.round((1 - layout.y() - layout.height()) * target.height);
        int top = (int) Math.round((1 - layout.y()) * target.height);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.resource().framebufferId());
        GL30.glBlitFramebuffer(0, 0, frame.width(), frame.height(), left, bottom, right, top,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
    }
}
