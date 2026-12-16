package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.BlockRule;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
abstract class WorldViewSodiumSliceMixin {
    @ModifyReturnValue(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private BlockState lattice$filterState(BlockState state, int x, int y, int z) {
        BlockRule rule = CameraRenderContext.currentFilter().blocks();
        if (rule != BlockRule.ALL && !state.isAir() && !rule.test(x, y, z, state)) return Blocks.AIR.defaultBlockState();
        return state;
    }

    @ModifyReturnValue(method = "getBlockEntity(III)Lnet/minecraft/world/level/block/entity/BlockEntity;", at = @At("RETURN"))
    private BlockEntity lattice$filterBlockEntity(BlockEntity entity, int x, int y, int z) {
        BlockRule rule = CameraRenderContext.currentFilter().blocks();
        return entity == null || rule == BlockRule.ALL || rule.test(x, y, z, entity.getBlockState()) ? entity : null;
    }
}
