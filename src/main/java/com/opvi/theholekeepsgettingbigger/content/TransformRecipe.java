package com.opvi.theholekeepsgettingbigger.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleItemRecipe;

/**
 * A custom recipe type that turns one item into another: {@code "type": "thehole:transform"}.
 * Recipes of this type live in {@code data/thehole/recipe/} like any other recipe:
 * <pre>
 * { "type": "thehole:transform", "ingredient": "minecraft:dirt", "result": { "id": "thehole:example_item" } }
 * </pre>
 * Nothing in vanilla uses this type: the mod decides when to apply it. Right now that's only
 * {@code /thehole recipe transform}; later it could be, say, items thrown into The Hole.
 */
public class TransformRecipe extends SingleItemRecipe {
    public static final MapCodec<TransformRecipe> MAP_CODEC = simpleMapCodec(TransformRecipe::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, TransformRecipe> STREAM_CODEC = simpleStreamCodec(TransformRecipe::new);

    public TransformRecipe(Recipe.CommonInfo commonInfo, Ingredient ingredient, ItemStackTemplate result) {
        super(commonInfo, ingredient, result);
    }

    @Override
    public RecipeType<TransformRecipe> getType() {
        return ModRecipes.TRANSFORM.get();
    }

    @Override
    public RecipeSerializer<TransformRecipe> getSerializer() {
        return ModRecipes.TRANSFORM_SERIALIZER.get();
    }

    @Override
    public String group() {
        return "";
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return ModRecipes.TRANSFORM_BOOK_CATEGORY.get();
    }
}
