package cn.kycraft.lattice.scripting.game;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A data-pack recipe that reuses vanilla matching and provides ingredient-specific remainders. */
record ScriptCraftingRecipe(Either<ShapedRecipe, ShapelessRecipe> recipe, List<Remainder> remainders) implements CraftingRecipe {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("lattice", "script_crafting");
    private static final int MAX_REMAINDERS = 32;
    private static final Codec<Either<ShapedRecipe, ShapelessRecipe>> RECIPE_CODEC = Codec.either(
            RecipeSerializer.SHAPED_RECIPE.codec().codec().fieldOf("shaped").codec(),
            RecipeSerializer.SHAPELESS_RECIPE.codec().codec().fieldOf("shapeless").codec());
    private static final MapCodec<ScriptCraftingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            RECIPE_CODEC.fieldOf("recipe").forGetter(ScriptCraftingRecipe::recipe),
            Remainder.CODEC.listOf(0, MAX_REMAINDERS).validate(ScriptCraftingRecipe::validateRemainders)
                    .optionalFieldOf("remainders", List.of()).forGetter(ScriptCraftingRecipe::remainders)
    ).apply(instance, ScriptCraftingRecipe::new));
    private static final StreamCodec<RegistryFriendlyByteBuf, ScriptCraftingRecipe> STREAM = StreamCodec.composite(
            ByteBufCodecs.either(RecipeSerializer.SHAPED_RECIPE.streamCodec(), RecipeSerializer.SHAPELESS_RECIPE.streamCodec()),
            ScriptCraftingRecipe::recipe,
            Remainder.STREAM.apply(ByteBufCodecs.list(MAX_REMAINDERS)), ScriptCraftingRecipe::remainders,
            ScriptCraftingRecipe::new);

    static final RecipeSerializer<ScriptCraftingRecipe> SERIALIZER = new RecipeSerializer<>() {
        @Override public MapCodec<ScriptCraftingRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, ScriptCraftingRecipe> streamCodec() { return STREAM; }
    };

    private record Remainder(Holder<Item> ingredient, ItemStack stack) {
        private static final Codec<Remainder> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BuiltInRegistries.ITEM.holderByNameCodec().fieldOf("ingredient").forGetter(Remainder::ingredient),
                ItemStack.STRICT_CODEC.fieldOf("stack").forGetter(Remainder::stack)
        ).apply(instance, Remainder::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, Remainder> STREAM = StreamCodec.composite(
                ByteBufCodecs.holderRegistry(Registries.ITEM), Remainder::ingredient,
                ItemStack.STREAM_CODEC, Remainder::stack, Remainder::new);
    }

    private static DataResult<List<Remainder>> validateRemainders(List<Remainder> remainders) {
        Set<Holder<Item>> ingredients = new HashSet<>();
        for (Remainder declaration : remainders) {
            if (!ingredients.add(declaration.ingredient())) return DataResult.error(() -> "Duplicate crafting remainder ingredient");
        }
        return DataResult.success(remainders);
    }

    private CraftingRecipe delegate() { return recipe.map(shaped -> shaped, shapeless -> shapeless); }

    @Override public CraftingBookCategory category() { return delegate().category(); }
    @Override public boolean matches(CraftingInput input, Level level) { return delegate().matches(input, level); }
    @Override public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return delegate().assemble(input, registries);
    }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return delegate().getResultItem(registries); }
    @Override public boolean canCraftInDimensions(int width, int height) { return delegate().canCraftInDimensions(width, height); }
    @Override public RecipeSerializer<?> getSerializer() { return SERIALIZER; }
    @Override public NonNullList<Ingredient> getIngredients() { return delegate().getIngredients(); }
    @Override public String getGroup() { return delegate().getGroup(); }
    @Override public boolean showNotification() { return delegate().showNotification(); }
    // Vanilla's recipe-book placer inspects the concrete native shaped type. Keep placement explicit.
    @Override public boolean isSpecial() { return true; }

    @Override public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = delegate().getRemainingItems(input);
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack item = input.getItem(slot);
            if (item.isEmpty()) continue;
            for (Remainder declaration : remainders) {
                if (item.is(declaration.ingredient())) {
                    remaining.set(slot, declaration.stack().copy());
                    break;
                }
            }
        }
        return remaining;
    }
}
