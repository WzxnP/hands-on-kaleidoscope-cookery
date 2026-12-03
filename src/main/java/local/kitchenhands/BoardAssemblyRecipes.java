package local.kitchenhands;

import com.pockyl.diegesis.api.client.StationView;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;

final class BoardAssemblyRecipes {
    private static final Set<String> DISHES = Set.of(
            "raw_zongzi", "raw_bamboo_tube_rice", "stuffed_dough_food", "raw_meatball",
            "cold_roasted_meat", "watermelon_platter");
    private static final Set<String> SANDWICHES = Set.of(
            "bacon_sandwich", "chicken_sandwich", "egg_sandwich", "hamburger");
    private static final Map<RecipeManager, List<RecipeHolder<CraftingRecipe>>> CACHE = new WeakHashMap<>();

    static List<RecipeHolder<CraftingRecipe>> choices(StationView view) {
        return CACHE.computeIfAbsent(view.level().getRecipeManager(), manager ->
                manager.getAllRecipesFor(RecipeType.CRAFTING).stream().filter(holder -> {
                    var recipe = holder.value();
                    if (!(recipe instanceof ShapelessRecipe) || !recipe.canCraftInDimensions(2, 2)) return false;
                    var stack = recipe.getResultItem(view.level().registryAccess());
                    var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                    return switch (id.getNamespace()) {
                        case KitchenHands.COOKERY -> DISHES.contains(id.getPath());
                        case "farmersdelight" -> SANDWICHES.contains(id.getPath());
                        default -> false;
                    };
                }).toList());
    }

    static void clear() { CACHE.clear(); }
    private BoardAssemblyRecipes() {}
}
