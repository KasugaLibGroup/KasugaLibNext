package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import cn.kycraft.lattice.scripting.game.ScriptGameEventBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CraftingMenu.class)
abstract class ScriptCraftingMenuMixin {
    @ModifyExpressionValue(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack lattice$preview(ItemStack output, AbstractContainerMenu menu, Level level, Player player,
                                            CraftingContainer slots, ResultContainer result, RecipeHolder<CraftingRecipe> previous,
                                            @Local CraftingInput input, @Local(ordinal = 1) RecipeHolder<CraftingRecipe> recipe) {
        if (level instanceof ServerLevel serverLevel && ScriptGameEventBridge.interceptCrafting(
                serverLevel, input, recipe.id(), output, player, null)) {
            result.setRecipeUsed(null);
            return ItemStack.EMPTY;
        }
        return output;
    }
}
