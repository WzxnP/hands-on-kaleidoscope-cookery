package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.*;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.*;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.soupbase.SoupBaseManager;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModRecipes;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.client.book.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import java.util.*;

final class StationBook implements BookSource {
    static final BookStyle STYLE = BookStyle.DEFAULT.withTextures(
            ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, "textures/entity/recipe_book.png"),
            ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, "textures/entity/recipe_book_paper.png"));
    private final KitchenHands.Station station;
    private static final Map<RecipeManager, EnumMap<KitchenHands.Station, List<BookPage>>> CACHE = new WeakHashMap<>();
    private static final Map<RecipeManager, List<BookPage>> ASSEMBLY = new WeakHashMap<>();

    static void recipesChanged(net.neoforged.neoforge.client.event.RecipesUpdatedEvent event) {
        CACHE.clear();
        ASSEMBLY.clear();
        BoardAssemblyRecipes.clear();
    }

    StationBook(KitchenHands.Station station) { this.station = station; }
    @Override public String memory() { return "kitchenhands." + station.path; }
    @Override public boolean openByDefault() { return true; }

    @Override public List<ItemStack> inStation(StationView view) {
        if (station == KitchenHands.Station.BOARD && BoardAssembly.isActive(view)) return BoardAssembly.inGrid(view);
        var entity = view.level().getBlockEntity(view.pos());
        if (entity instanceof PotBlockEntity pot && pot.getStatus() == 0) return pot.getInputs();
        if (entity instanceof StockpotBlockEntity soup && soup.getStatus() == 1) return soup.getInputs();
        if (entity instanceof ChoppingBoardBlockEntity board) return List.of(board.getCurrentCutStack());
        if (entity instanceof MillstoneBlockEntity mill) return List.of(mill.getInput());
        if (entity instanceof TeapotBlockEntity tea && tea.getStatus() == 0) return List.of(tea.getInput());
        if (entity instanceof ShawarmaSpitBlockEntity spit) return List.of(spit.cookingItem);
        if (entity instanceof SteamerBlockEntity steam) {
            var raw = new ArrayList<ItemStack>();
            for (int i = 0; i < steam.getItems().size(); i++)
                if (steam.getCookingTime()[i] > 0) raw.add(steam.getItems().get(i));
            return raw;
        }
        return List.of();
    }

    @Override public List<BookPage> pages(StationView view) {
        var manager = view.level().getRecipeManager();
        if (station == KitchenHands.Station.BOARD && BoardAssembly.isActive(view)) {
            return ASSEMBLY.computeIfAbsent(manager, ignored -> BoardAssemblyRecipes.choices(view).stream()
                    .map(entry -> new BookPage(entry.id(), entry.value().getResultItem(view.level().registryAccess()),
                            entry.value().getIngredients(), List.of(), null, null, null)).toList());
        }
        var stations = CACHE.computeIfAbsent(manager, ignored -> new EnumMap<>(KitchenHands.Station.class));
        return stations.computeIfAbsent(station, ignored -> readPages(view, manager));
    }

    private List<BookPage> readPages(StationView view, RecipeManager manager) {
        var entries = new ArrayList<RecipeHolder<?>>();
        switch (station) {
            case POT -> {
                entries.addAll(manager.getAllRecipesFor(ModRecipes.POT_RECIPE));
                entries.addAll(manager.getAllRecipesFor(ModRecipes.FLEX_POT_RECIPE));
            }
            case SOUP -> {
                entries.addAll(manager.getAllRecipesFor(ModRecipes.STOCKPOT_RECIPE));
                entries.addAll(manager.getAllRecipesFor(ModRecipes.FLEX_STOCKPOT_RECIPE));
            }
            case BOARD -> entries.addAll(manager.getAllRecipesFor(ModRecipes.CHOPPING_BOARD_RECIPE));
            case TEA -> entries.addAll(manager.getAllRecipesFor(ModRecipes.TEAPOT_RECIPE));
            case STEAM -> entries.addAll(manager.getAllRecipesFor(ModRecipes.STEAMER_RECIPE));
            case TRAY -> entries.addAll(manager.getAllRecipesFor(ModRecipes.BAMBOO_TRAY_RECIPE));
            case SPIT -> entries.addAll(manager.getAllRecipesFor(RecipeType.CAMPFIRE_COOKING));
            case MILL -> entries.addAll(manager.getAllRecipesFor(ModRecipes.MILLSTONE_RECIPE));
        }
        var pages = new ArrayList<BookPage>();
        for (var entry : entries) {
            Recipe<?> recipe = entry.value();
            ItemStack result = recipe.getResultItem(view.level().registryAccess());
            if (result.isEmpty()) continue;
            List<Ingredient> inputs = recipe.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
            var foot = new ArrayList<ItemStack>();
            Component note = null;
            if (recipe instanceof PotRecipe wok) {
                addCarrier(foot, wok.carrier(), result.getCount());
                note = stirs(wok.stirFryCount());
            } else if (recipe instanceof FlexPotRecipe wok) {
                addCarrier(foot, wok.carrier(), result.getCount());
                note = stirs(wok.stirFryCount());
            } else if (recipe instanceof StockpotRecipe soup) {
                addLiquid(foot, soup.soupBase());
                addCarrier(foot, soup.carrier(), 1);
            } else if (recipe instanceof FlexStockpotRecipe soup) {
                addLiquid(foot, soup.soupBase());
                addCarrier(foot, soup.carrier(), 1);
            } else if (recipe instanceof TeapotRecipe tea) {
                inputs = Collections.nCopies(tea.ingredientCount(), tea.ingredient());
                addLiquid(foot, tea.teaFluid());
                note = seconds(tea.time());
            } else if (recipe instanceof ChoppingBoardRecipe board) {
                foot.addAll(board.getResults().stream().skip(1).toList());
                note = Component.translatable("kitchenhands.cuts", board.getCutCount());
            } else if (recipe instanceof BambooTrayRecipe tray) {
                note = Component.translatable("kitchenhands.book." + tray.getSubtype().getSerializedName());
            } else if (recipe instanceof SteamerRecipe steam) {
                note = seconds(steam.getCookTick());
            } else if (recipe instanceof MillstoneRecipe mill) {
                for (var output : mill.results().stream().skip(1).toList())
                    if (!output.isEmpty()) foot.add(output.stack());
            }
            pages.add(new BookPage(entry.id(), result, inputs, foot, note, null, null));
        }
        return List.copyOf(pages);
    }

    private static void addLiquid(List<ItemStack> foot, ResourceLocation id) {
        var base = SoupBaseManager.getSoupBase(id);
        if (base != null && !base.getDisplayStack().isEmpty()) {
            foot.add(base.getDisplayStack());
            return;
        }
        BuiltInRegistries.FLUID.getOptional(id).map(fluid -> fluid.getBucket().getDefaultInstance())
                .filter(stack -> !stack.isEmpty()).ifPresent(foot::add);
    }

    private static void addCarrier(List<ItemStack> foot, Ingredient carrier, int count) {
        var options = carrier.getItems();
        if (options.length != 0) foot.add(options[0].copyWithCount(count));
    }

    private static Component stirs(int count) {
        return Component.translatable("kitchenhands.book.stirs", count);
    }

    private static Component seconds(int ticks) {
        return Component.translatable("kitchenhands.book.seconds", (Math.max(0L, ticks) + 19) / 20);
    }
}
