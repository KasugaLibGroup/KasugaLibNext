package cn.kycraft.lattice.test.registration.minecraft.block_entity;

import cn.kycraft.lattice.test.registration.minecraft.block.BlockRegistryTest;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class TestBlockEntity extends BlockEntity {
    public TestBlockEntity(BlockPos pos, BlockState blockState) {
        super(BlockEntityRegistryTest.TEST_CUSTOM_BLOCK_ENTITY.getEntry(), pos, blockState);
    }
}
