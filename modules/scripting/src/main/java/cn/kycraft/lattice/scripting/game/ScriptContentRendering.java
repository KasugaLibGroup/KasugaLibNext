package cn.kycraft.lattice.scripting.game;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.content.document.DocumentItemRenderer;
import cn.kycraft.lattice.core.rendering.SpecialRenderingRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderType;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.UmlModelEntityRenderer;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.DynamicFluidContainerModel;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

@Context
@BeanOnlyIn.Client
final class ScriptContentRendering {
    @Inject ScriptContentRegistration content;
    @Inject @Named("modEventBus") IEventBus modBus;
    @Inject @Named("forgeEventBus") IEventBus gameBus;
    private final Map<Entity, McModelHandle> models = new IdentityHashMap<>();

    @PostConstruct
    void install() {
        modBus.addListener(this::register);
        modBus.addListener(this::registerItemModels);
        modBus.addListener(this::registerBucketColors);
        gameBus.addListener(this::removeModel);
        gameBus.addListener(this::unloadModels);
    }

    private void register(EntityRenderersEvent.RegisterRenderers event) {
        for (ScriptContentRegistration.RegisteredRenderer<?> entry : content.entityRenderers()) registerRenderer(event, entry);
    }

    private <T extends Entity & ScriptEntityLifecycle.Owner> void registerRenderer(EntityRenderersEvent.RegisterRenderers event,
            ScriptContentRegistration.RegisteredRenderer<T> entry) {
        event.registerEntityRenderer(entry.reg().getEntry(), context -> new Display<T>(context, entry.visual(), entry.width()));
    }

    private void registerItemModels(RegisterClientExtensionsEvent event) {
        DocumentItemRenderer document = new DocumentItemRenderer();
        for (ItemReg<Item> item : content.documentItems()) SpecialRenderingRegistry.register(item.getEntry(), document);
        content.documentComponents().forEach((component, definition) ->
                DocumentItemRenderer.registerComponentRenderer(component.getEntry(), (text, stack, buffer, pose, light) ->
                        renderDocumentComponent(definition, text, buffer, pose, light)));
        for (ScriptContentRegistration.RegisteredItemModel registration : content.itemModels()) {
            Item item = registration.reg().getEntry();
            ScriptContentDefinitions.ModelBinding model = registration.model();
            ItemModelRenderers.register(item, model.id(), model.member(), model.scale());
            event.registerItem(ItemModelRenderers.clientExtensions(), item);
        }
    }

    private static void renderDocumentComponent(ScriptDocumentText definition, String value, MultiBufferSource buffer,
                                                PoseStack pose, int light) {
        pose.pushPose();
        try {
            for (ScriptDocumentText.Layer layer : definition.layers()) {
                Matrix4f matrix = pose.last().pose();
                switch (layer) {
                    case ScriptDocumentText.Text text -> Minecraft.getInstance().font.drawInBatch(
                            text.resolve(value), text.x(), text.y(), text.color(), false, matrix, buffer,
                            Font.DisplayMode.NORMAL, 0, light);
                    case ScriptDocumentText.Quad quad -> {
                        boolean textured = quad.texture() != null;
                        VertexConsumer vertices = buffer.getBuffer(textured ? RenderType.text(quad.texture()) : RenderType.textBackground());
                        int right = quad.x() + quad.width(), bottom = quad.y() + quad.height();
                        documentVertex(vertices, matrix, quad.x(), bottom, 0, 1, quad.color(), light, textured);
                        documentVertex(vertices, matrix, right, bottom, 1, 1, quad.color(), light, textured);
                        documentVertex(vertices, matrix, right, quad.y(), 1, 0, quad.color(), light, textured);
                        documentVertex(vertices, matrix, quad.x(), quad.y(), 0, 0, quad.color(), light, textured);
                    }
                }
                pose.translate(0, 0, -0.015625);
            }
        } finally {
            pose.popPose();
        }
    }

    private static void documentVertex(VertexConsumer vertices, Matrix4f matrix, int x, int y, int u, int v,
                                       int color, int light, boolean textured) {
        VertexConsumer vertex = vertices.addVertex(matrix, x, y, 0).setColor(color).setLight(light);
        if (textured) vertex.setUv(u, v);
    }

    private void registerBucketColors(RegisterColorHandlersEvent.Item event) {
        DynamicFluidContainerModel.Colors colors = new DynamicFluidContainerModel.Colors();
        for (ItemReg<ScriptContentItem.AsBucket> bucket : content.fluidBuckets()) {
            event.register(colors, bucket.getEntry());
        }
    }

    private void removeModel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof ScriptEntityLifecycle.Owner) {
            McModelHandle removed = models.remove(event.getEntity());
            if (removed != null) removed.destroy();
        }
    }

    private void unloadModels(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof Level level) || !level.isClientSide()) return;
        Iterator<Map.Entry<Entity, McModelHandle>> iterator = models.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Entity, McModelHandle> entry = iterator.next();
            if (entry.getKey().level() != level) continue;
            entry.getValue().destroy();
            iterator.remove();
        }
    }

    private final class Display<T extends Entity & ScriptEntityLifecycle.Owner> extends UmlModelEntityRenderer<T> {
        private final ItemRenderer renderer;
        private final ItemStack item;
        private final float scale;
        private final ScriptEntityVisual.Facing facing;
        private final @Nullable ScriptContentDefinitions.ModelBinding binding;

        Display(EntityRendererProvider.Context context, ScriptEntityVisual definition, float width) {
            super(context);
            renderer = context.getItemRenderer();
            item = new ItemStack(BuiltInRegistries.ITEM.getOptional(definition.displayItem()).orElse(Items.ARMOR_STAND));
            scale = definition.displayScale();
            binding = definition.model();
            facing = definition.facing();
            shadowRadius = definition.shadowRadius() >= 0 ? definition.shadowRadius() : width * 0.5F;
        }

        @Override protected ResourceLocation modelTexture(T entity) { return TextureAtlas.LOCATION_BLOCKS; }

        @Override protected @Nullable ModelInstance resolveModel(T entity) {
            if (entity.scripting().animation() != null) return entity.scripting().animation().clientModel();
            McModelHandle handle = models.get(entity);
            return handle == null || !handle.isMounted() ? null : handle.instance();
        }

        @Override
        public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            if (!entity.isInvisible()) {
                if (binding == null || !positionModel(entity, partialTick)) {
                    renderItem(entity, orientation(entity, yaw, partialTick), pose, buffers, light);
                } else super.render(entity, yaw, partialTick, pose, buffers, light);
            }
            renderVanillaDetails(entity, yaw, partialTick, pose, buffers, light);
        }

        private boolean positionModel(T entity, float partialTick) {
            float yaw = entity instanceof LivingEntity living ? Mth.rotLerp(partialTick, living.yBodyRotO, living.yBodyRot)
                    : Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
            Quaternionf rotation = orientation(entity, yaw, partialTick);
            if (binding.stateMachine() != null) {
                ModelInstance model = resolveModel(entity);
                if (model == null || model.isClosed()) return false;
                Vec3 position = entity.getPosition(partialTick);
                SkeletonInstance skeleton = model.getSkeletonInstance();
                skeleton.setWorldRootPosition(new Vector3d(position.x, position.y, position.z));
                Matrix4f pose = new Matrix4f().translation(skeleton.getTransform().getPosition()).rotate(rotation).scale(binding.scale());
                skeleton.getTransform().set(pose);
                return true;
            }
            McModelHandle handle = models.computeIfAbsent(entity, ignored ->
                    McModelHandle.of(binding.id(), binding.member(),
                            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "script_entity/" + UUID.randomUUID()), null)
                            .scheduleVanillaRenderer().setPose(new Transform().set(new Matrix4f().scaling(binding.scale()))));
            if (!handle.mount()) return false;
            handle.setPos(entity.getPosition(partialTick));
            handle.setRotation(rotation);
            return true;
        }

        private Quaternionf orientation(T entity, float yaw, float partialTick) {
            Quaternionf rotation = new Quaternionf();
            return switch (facing) {
                case YAW -> rotation.rotationY((180 - yaw) * Mth.DEG_TO_RAD);
                case HEADING -> rotation.rotationYXZ((180 - yaw) * Mth.DEG_TO_RAD, entity.getViewXRot(partialTick) * Mth.DEG_TO_RAD, 0);
                case CAMERA -> rotation.set(entityRenderDispatcher.cameraOrientation());
                case FIXED -> rotation;
            };
        }

        private void renderItem(Entity entity, Quaternionf rotation, PoseStack pose, MultiBufferSource buffers, int light) {
            pose.pushPose();
            pose.translate(0, entity.getBbHeight() * 0.5F, 0);
            pose.mulPose(rotation);
            pose.scale(scale, scale, scale);
            renderer.renderStatic(item, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, pose, buffers,
                    entity.level(), entity.getId());
            pose.popPose();
        }
    }
}
