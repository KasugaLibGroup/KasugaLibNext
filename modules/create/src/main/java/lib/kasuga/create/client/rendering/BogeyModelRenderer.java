package lib.kasuga.create.client.rendering;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlockEntity;
import com.simibubi.create.content.trains.bogey.BogeyRenderer;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import lib.kasuga.KasugaLib;
import lib.kasuga.create.proxy.BogeyModels;
import lib.kasuga.create.proxy.BogeyRoots;
import lib.kasuga.create.proxy.ContraptionBogeyProxy;
import lib.kasuga.rendering.models.mc.api.McModelAssemblies;
import lib.kasuga.rendering.models.mc.backend.UmlPreviewSource;
import lib.kasuga.rendering.models.mc.dynamic.fsm.KasugaModelPipelines;
import lib.kasuga.rendering.models.mc.proxies.ModelPart;
import lib.kasuga.rendering.models.mc.scene.LayerLayout;
import lib.kasuga.rendering.models.mc.scene.MinecraftModelSource;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.Model;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;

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

    /** Draws at Create's carriage pose when it calls the non-instanced bogey renderer. */
    public static BogeyRenderer forContraption(
            BogeySizes.BogeySize size,
            BiFunction<ResourceLocation, Supplier<Float>, @Nullable List<ModelPart>> bindParts
    ) {
        return new BogeyRenderer() {
            private final Map<ResourceLocation, List<ModelPart>> boundParts = new HashMap<>();
            private float angle;

            @Override
            public void render(CompoundTag data, float wheelAngle, float partialTick, PoseStack pose,
                               MultiBufferSource buffers, int light, int overlay, boolean inContraption) {
                if (!inContraption) return;
                ResourceLocation style = BogeyModels.styleIdOf(data);
                BogeyModels.Placement placement = BogeyModels.resolve(style, size.id());
                if (placement == null) return;

                angle = wheelAngle;
                List<ModelPart> parts = boundParts.computeIfAbsent(style, id -> bindParts.apply(id, () -> angle));
                if (parts == null) parts = placement.parts();
                Transform root = new Transform().translate(0f,
                        ContraptionBogeyProxy.CREATE_ORIGIN_LIFT + placement.yOffset(), 0f);
                renderParts(new MinecraftModelSource.Context(pose, buffers, RenderSystem.getProjectionMatrix(),
                        partialTick, light, RenderSystem.getModelViewMatrix()), root, parts);
            }
        };
    }

    static void renderPlaced(MinecraftModelSource.Context context, BlockPos pos, BlockState state,
                             BogeyModels.Placement placement) {
        Transform root = BogeyRoots.of(pos, state, placement.yOffset())
                .rotate(0f, placement.placedYaw(), 0f, true);
        renderParts(context, root, placement.parts());
    }

    private static void renderParts(MinecraftModelSource.Context context, Transform root, List<ModelPart> parts) {
        PoseStack pose = context.pose();
        pose.pushPose();
        try {
            pose.mulPose(root.transform());
            for (ModelPart part : parts) {
                McModelAssemblies.Reference key = new McModelAssemblies.Reference(part.model(), part.modelName());
                UmlPreviewSource source = MODELS.computeIfAbsent(key,
                        reference -> UmlPreviewSource.forWorld(() -> publishedModel(reference)));
                MinecraftModelSource.Snapshot snapshot = source.snapshot(LayerLayout.ASSEMBLED, context.partialTick());
                if (snapshot == null) continue;
                pose.pushPose();
                try {
                    pose.mulPose(part.sampleFramePose(context.partialTick()).transform());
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
