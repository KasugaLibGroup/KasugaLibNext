package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.BlockRule;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderChunkRegion.class)
abstract class WorldViewChunkRegionMixin {
    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState lattice$filterState(BlockState state, BlockPos pos) {
        BlockRule rule = CameraRenderContext.currentFilter().blocks();
        if (rule != BlockRule.ALL && !state.isAir() && !rule.test(pos.getX(), pos.getY(), pos.getZ(), state)) {
            return Blocks.AIR.defaultBlockState();
        }
        return state;
    }

    @ModifyExpressionValue(method = "getFluidState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/RenderChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState lattice$filterFluid(BlockState state, BlockPos pos) {
        return lattice$filterState(state, pos);
    }

    @ModifyReturnValue(method = "getBlockEntity", at = @At("RETURN"))
    private BlockEntity lattice$filterBlockEntity(BlockEntity entity, BlockPos pos) {
        BlockRule rule = CameraRenderContext.currentFilter().blocks();
        return entity == null || rule == BlockRule.ALL || rule.test(pos.getX(), pos.getY(), pos.getZ(), entity.getBlockState())
                ? entity : null;
    }
}
