package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import local.kitchenhands.StockpotServing;
import local.kitchenhands.StockpotContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = StockpotBlockEntity.class, remap = false)
abstract class StockpotAwardMixin implements StockpotServing.RecipeAccess {
    @Shadow private ResourceLocation recipeId;

    @Override public ResourceLocation kitchenhands$servingRecipe() { return recipeId; }

    @ModifyArg(method = "addSoupBase", at = @At(value = "INVOKE", target =
            "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"), index = 1)
    private ItemStack kitchenhands$returnBaseContainer(ItemStack returned) {
        StockpotContents.remainder(returned);
        return returned;
    }

    @ModifyArg(method = "takeOutProduct", at = @At(value = "INVOKE", target =
            "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"), index = 1)
    private ItemStack kitchenhands$observeServing(ItemStack result) {
        StockpotServing.award(result);
        return result;
    }
}
