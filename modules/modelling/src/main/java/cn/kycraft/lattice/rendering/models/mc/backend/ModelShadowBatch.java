package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.scene.CachedBlockGeometry;
import cn.kycraft.lattice.rendering.models.mc.scene.DiscardedVertices;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Posed geometry borrowed for one world view. No animation updates during light or peel replays. */
public final class ModelShadowBatch implements CachedBlockGeometry.Sink {
    private record ModelDraw(BackendInstance instance, PoseStack.Pose pose, ModelRenderPass pass) {}
    private record BlockDraw(CachedBlockGeometry.Layer layer, Matrix4f pose) {}
    private final List<ModelDraw> models = new ArrayList<>();
    private final List<BlockDraw> blocks = new ArrayList<>();

    public void clear() {
        models.clear();
        blocks.clear();
    }

    public boolean isEmpty() { return models.isEmpty() && blocks.isEmpty(); }

    void record(BackendInstance instance, PoseStack.Pose pose, ModelRenderPass pass) {
        models.add(new ModelDraw(instance, pose.copy(), pass));
    }

    @Override public VertexConsumer getBuffer(RenderType type) { return DiscardedVertices.INSTANCE; }
    @Override public boolean needsTranslucentSort() { return false; }

    @Override public void drawCached(CachedBlockGeometry.Layer layer, MinecraftModelSource.Context context) {
        if (layer.type().format() == DefaultVertexFormat.BLOCK) {
            blocks.add(new BlockDraw(layer, new Matrix4f(context.pose().last().pose())));
        }
    }

    public void draw(Matrix4f view, Matrix4f projection, RenderType modelType, RenderType blockType,
                     boolean translucent) {
        if (!blocks.isEmpty()) {
            blockType.setupRenderState();
            try {
                Matrix4f transform = new Matrix4f();
                for (BlockDraw draw : blocks) {
                    if (draw.layer.isClosed()) continue;
                    draw.layer.draw(transform.set(view).mul(draw.pose), projection);
                }
            } finally {
                blockType.clearRenderState();
            }
        }
        for (ModelDraw draw : models) {
            if (draw.instance.getModel().isClosed()) continue;
            if (translucent && draw.pass != ModelRenderPass.TRANSLUCENT) continue;
            draw.instance.drawPreparedBuffer(draw.pass, draw.pose, modelType, view, projection,
                    0, 1, OitRenderer.NORMAL, DepthBias.NONE);
        }
    }
}
