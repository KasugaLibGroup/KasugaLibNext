package lib.kasuga.scripting.game;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.KasugaLib;
import lib.kasuga.content.document.DocumentItemRenderer;
import lib.kasuga.core.rendering.SpecialRenderingRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import lib.kasuga.inject.class_loader.BeanOnlyIn;
import lib.kasuga.rendering.models.mc.api.McModelHandle;
import lib.kasuga.rendering.models.mc.api.item.ItemModelRenderers;
import lib.kasuga.registration.minecraft.item.ItemReg;
import lib.kasuga.rendering.models.mc.backend.schedule.UmlModelEntityRenderer;
import lib.kasuga.rendering.models.uml.dynamic.ModelInstance;
import lib.kasuga.rendering.models.uml.dynamic.SkeletonInstance;
import lib.kasuga.rendering.models.uml.math.Transform;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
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
    private final Map<ScriptContentMob, McModelHandle> models = new IdentityHashMap<>();

    @PostConstruct
    void install() {
        modBus.addListener(this::register);
        modBus.addListener(this::registerItemModels);
        modBus.addListener(this::registerBucketColors);
        gameBus.addListener(this::removeModel);
        gameBus.addListener(this::unloadModels);
    }

    private void register(EntityRenderersEvent.RegisterRenderers event) {
        for (ScriptContentRegistration.RegisteredEntity entity : content.entities()) {
            event.registerEntityRenderer(entity.reg().getEntry(), context -> new Display(context, entity.definition()));
        }
    }

    private void registerItemModels(RegisterClientExtensionsEvent event) {
        DocumentItemRenderer document = new DocumentItemRenderer();
        for (ItemReg<Item> item : content.documentItems()) SpecialRenderingRegistry.register(item.getEntry(), document);
        content.documentComponents().forEach((component, definition) ->
                DocumentItemRenderer.registerComponentRenderer(component.getEntry(), (text, stack, buffer, pose, light) ->
                        Minecraft.getInstance().font.drawInBatch(text, definition.x(), definition.y(), definition.color(),
                                false, pose.last().pose(), buffer, Font.DisplayMode.NORMAL, 0, light)));
        for (ScriptContentRegistration.RegisteredItemModel registration : content.itemModels()) {
            Item item = registration.reg().getEntry();
            ScriptContentDefinitions.ModelBinding model = registration.model();
            ItemModelRenderers.register(item, model.id(), model.member(), model.scale());
            event.registerItem(ItemModelRenderers.clientExtensions(), item);
        }
    }

    private void registerBucketColors(RegisterColorHandlersEvent.Item event) {
        DynamicFluidContainerModel.Colors colors = new DynamicFluidContainerModel.Colors();
        for (ItemReg<ScriptContentItem.AsBucket> bucket : content.fluidBuckets()) {
            event.register(colors, bucket.getEntry());
        }
    }

    private void removeModel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof ScriptContentMob mob) {
            McModelHandle removed = models.remove(mob);
            if (removed != null) removed.destroy();
        }
    }

    private void unloadModels(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof Level level) || !level.isClientSide()) return;
        Iterator<Map.Entry<ScriptContentMob, McModelHandle>> iterator = models.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<ScriptContentMob, McModelHandle> entry = iterator.next();
            if (entry.getKey().level() != level) continue;
            entry.getValue().destroy();
            iterator.remove();
        }
    }

    private final class Display extends UmlModelEntityRenderer<ScriptContentMob> {
        private final ItemRenderer renderer;
        private final ItemStack item;
        private final float scale;
        private final @Nullable ScriptContentDefinitions.ModelBinding binding;

        Display(EntityRendererProvider.Context context, ScriptContentDefinitions.Entity definition) {
            super(context);
            renderer = context.getItemRenderer();
            item = new ItemStack(BuiltInRegistries.ITEM.getOptional(definition.displayItem()).orElse(Items.ARMOR_STAND));
            scale = definition.displayScale();
            binding = definition.model();
            shadowRadius = definition.width() * 0.5F;
        }

        @Override protected ResourceLocation modelTexture(ScriptContentMob entity) { return TextureAtlas.LOCATION_BLOCKS; }

        @Override protected @Nullable ModelInstance resolveModel(ScriptContentMob entity) {
            if (entity.animation() != null) return entity.animation().clientModel();
            McModelHandle handle = models.get(entity);
            return handle == null || !handle.isMounted() ? null : handle.instance();
        }

        @Override
        public void render(ScriptContentMob entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            if (!entity.isInvisible()) {
                if (binding == null || !positionModel(entity, partialTick)) renderItem(entity, yaw, pose, buffers, light);
                else super.render(entity, yaw, partialTick, pose, buffers, light);
            }
            renderVanillaDetails(entity, yaw, partialTick, pose, buffers, light);
        }

        private boolean positionModel(ScriptContentMob entity, float partialTick) {
            if (binding.stateMachine() != null) {
                ModelInstance model = resolveModel(entity);
                if (model == null || model.isClosed()) return false;
                Vec3 position = entity.getPosition(partialTick);
                SkeletonInstance skeleton = model.getSkeletonInstance();
                skeleton.setWorldRootPosition(new Vector3d(position.x, position.y, position.z));
                float rotation = (180 - Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot)) * Mth.DEG_TO_RAD;
                Matrix4f pose = new Matrix4f().translation(skeleton.getTransform().getPosition()).rotateY(rotation).scale(binding.scale());
                skeleton.getTransform().set(pose);
                return true;
            }
            McModelHandle handle = models.computeIfAbsent(entity, ignored ->
                    McModelHandle.of(binding.id(), binding.member(),
                            ResourceLocation.fromNamespaceAndPath(KasugaLib.MODID, "script_entity/" + UUID.randomUUID()), null)
                            .scheduleVanillaRenderer().setPose(new Transform().set(new Matrix4f().scaling(binding.scale()))));
            if (!handle.mount()) return false;
            handle.setPos(entity.getPosition(partialTick));
            handle.setRotationDegrees(0, 180 - Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot), 0);
            return true;
        }

        private void renderItem(Entity entity, float yaw, PoseStack pose, MultiBufferSource buffers, int light) {
            pose.pushPose();
            pose.translate(0, entity.getBbHeight() * 0.5F, 0);
            pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            pose.scale(scale, scale, scale);
            renderer.renderStatic(item, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, pose, buffers,
                    entity.level(), entity.getId());
            pose.popPose();
        }
    }
}
