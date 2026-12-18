package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Custom recipe types.
 * <p>
 * Ordinary recipes (crafting, smelting, stonecutting...) need no code at all: add a JSON file to
 * {@code data/thehole/recipe/}, like {@code example_item.json}. You only need this class for a new
 * <i>kind</i> of recipe, like {@link TransformRecipe}: register a type, a serializer and a recipe book category.
 */
public final class ModRecipes {
    public static final DeferredRegister<RecipeType<?>> TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, TheHoleKeepsGettingBigger.MODID);
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, TheHoleKeepsGettingBigger.MODID);
    public static final DeferredRegister<RecipeBookCategory> BOOK_CATEGORIES = DeferredRegister.create(Registries.RECIPE_BOOK_CATEGORY, TheHoleKeepsGettingBigger.MODID);

    // thehole:transform
    public static final DeferredHolder<RecipeType<?>, RecipeType<TransformRecipe>> TRANSFORM = TYPES.register("transform", id -> new RecipeType<>() {
        @Override
        public String toString() {
            return id.toString();
        }
    });
    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<TransformRecipe>> TRANSFORM_SERIALIZER =
        SERIALIZERS.register("transform", () -> new RecipeSerializer<>(TransformRecipe.MAP_CODEC, TransformRecipe.STREAM_CODEC));
    public static final DeferredHolder<RecipeBookCategory, RecipeBookCategory> TRANSFORM_BOOK_CATEGORY =
        BOOK_CATEGORIES.register("transform", RecipeBookCategory::new);

    private ModRecipes() {}
}
