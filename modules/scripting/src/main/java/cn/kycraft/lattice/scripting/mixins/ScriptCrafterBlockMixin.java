package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import cn.kycraft.lattice.scripting.game.ScriptGameEventBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrafterBlock.class)
abstract class ScriptCrafterBlockMixin {
    @ModifyExpressionValue(method = "dispenseFrom", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack lattice$preview(ItemStack output, BlockState state, ServerLevel level, BlockPos pos,
                                     @Local CraftingInput input, @Local RecipeHolder<CraftingRecipe> recipe) {
        return ScriptGameEventBridge.interceptCrafting(level, input, recipe.id(), output, null, pos)
                ? ItemStack.EMPTY : output;
    }
}
