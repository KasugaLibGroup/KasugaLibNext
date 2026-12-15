package cn.kycraft.lattice.registration.beans.rendering;


import cn.kycraft.lattice.content.document.DocumentComponentType;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentRendererSupplier;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityRendererBuilder;
import cn.kycraft.lattice.registration.minecraft.entity.EntityRendererBuilder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.function.Supplier;

public interface RenderingRegistry {
    public <T extends BlockEntity> void registerBlockEntityRenderer(BlockEntityType<T> blockEntityType, Supplier<BlockEntityRendererBuilder<T>> supplier);

    <E extends Entity> void registerEntityRenderer(EntityType<E> validEntity, Supplier<EntityRendererBuilder<E>> provider);

    public <T, S extends DocumentComponentType<T>> void registerDocumentComponentRenderer(S componentType, Supplier<DocumentComponentRendererSupplier<T>> rendererSupplier);
}
