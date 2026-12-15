package cn.kycraft.lattice.testing.element;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.renderer.BlockEntityRendererReg;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;

@Context()
public class ElementModule {
    public static BlockReg<TestBlock> TEST_BLOCK = BlockReg.of("ui_test", TestBlock::new)
            .withDefaultBlockItem("ui_test")
            .setParent(LatticeApplication.REGISTRY);

    public static BlockEntityReg<TestBlockEntity> TEST_BLOCK_ENTITY = BlockEntityReg.of("ui_test_entity", TestBlockEntity::new)
            .validBlocks(TEST_BLOCK::getEntry)
            .setParent(LatticeApplication.REGISTRY);

    public static BlockEntityRendererReg<TestBlockEntity> TEST_BLOCK_ENTITY_RENDERER =
            new BlockEntityRendererReg<TestBlockEntity>(()->TestBlockEntityRenderer::new)
            .withBlockEntity(TEST_BLOCK_ENTITY)
            .setParent(LatticeApplication.REGISTRY);
}
