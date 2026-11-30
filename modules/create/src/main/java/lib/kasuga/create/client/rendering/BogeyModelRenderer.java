package lib.kasuga.create.client.rendering;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlockEntity;
import lib.kasuga.KasugaLib;
import lib.kasuga.create.proxy.BogeyModels;
import lib.kasuga.create.proxy.BogeyRoots;
import lib.kasuga.rendering.models.mc.api.McModelAssemblies;
import lib.kasuga.rendering.models.mc.backend.UmlPreviewSource;
import lib.kasuga.rendering.models.mc.dynamic.fsm.KasugaModelPipelines;
import lib.kasuga.rendering.models.mc.proxies.ModelPart;
import lib.kasuga.rendering.models.mc.scene.LayerLayout;
import lib.kasuga.rendering.models.mc.scene.MinecraftModelSource;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.Model;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** Draws a bogey in a caller's local frame, without installing a world model for that host. */
@EventBusSubscriber(modid = KasugaLib.MODID, value = Dist.CLIENT)
public final class BogeyModelRenderer {
    private static final Map<McModelAssemblies.Reference, UmlPreviewSource> MODELS = new HashMap<>();

    private BogeyModelRenderer() {}

    /** The placed bogey's world proxy owns the normal block. Create supplies a virtual level for previews. */
    public static <T extends AbstractBogeyBlockEntity> BlockEntityRenderer<T> forVirtualBlock(
            BlockEntityRendererProvider.Context ignored
    ) {
        return (bogey, partialTick, pose, buffers, light, overlay) -> {
            if (bogey.getLevel() == null || bogey.getLevel() == Minecraft.getInstance().level) return;
            BlockState state = bogey.getBlockState();
            if (!(state.getBlock() instanceof AbstractBogeyBlock<?> block)) return;
            BogeyModels.Placement placement = BogeyModels.resolve(bogey.getStyle(), block.getSize());
            if (placement == null) return;
            renderPlaced(new MinecraftModelSource.Context(pose, buffers, RenderSystem.getProjectionMatrix(),
                    partialTick, light, RenderSystem.getModelViewMatrix()), BlockPos.ZERO, state, placement);
        };
    }

    static void renderPlaced(MinecraftModelSource.Context context, BlockPos pos, BlockState state,
                             BogeyModels.Placement placement) {
        Transform root = BogeyRoots.of(pos, state, placement.yOffset())
                .rotate(0f, placement.placedYaw(), 0f, true);
        PoseStack pose = context.pose();
        pose.pushPose();
        try {
            pose.mulPose(root.transform());
            for (ModelPart part : placement.parts()) {
                McModelAssemblies.Reference key = new McModelAssemblies.Reference(part.model(), part.modelName());
                UmlPreviewSource source = MODELS.computeIfAbsent(key,
                        reference -> new UmlPreviewSource(() -> publishedModel(reference)));
                MinecraftModelSource.Snapshot snapshot = source.snapshot(LayerLayout.ASSEMBLED, context.partialTick());
                if (snapshot == null) continue;
                pose.pushPose();
                try {
                    pose.mulPose(part.local().transform());
                    snapshot.render(context);
                } finally {
                    pose.popPose();
                }
            }
        } finally {
            pose.popPose();
        }
    }

    private static @Nullable Model publishedModel(McModelAssemblies.Reference reference) {
        McModelAssemblies.PublishedSource source = KasugaModelPipelines.publishedSource(reference);
        return source == null ? null : source.pipeline().getModel(source.key());
    }

    @SubscribeEvent
    public static void levelUnloaded(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        for (UmlPreviewSource source : MODELS.values()) source.close();
        MODELS.clear();
    }
}
