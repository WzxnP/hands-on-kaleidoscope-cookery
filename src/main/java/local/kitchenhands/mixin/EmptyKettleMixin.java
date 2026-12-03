package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.serializer.TeapotRecipeSerializer;
import local.kitchenhands.KettleContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TeapotBlockEntity.class, remap = false)
abstract class EmptyKettleMixin implements KettleContents {
    @Shadow private ItemStack input;
    @Shadow private ItemStack result;
    @Shadow private int currentTick;
    @Shadow private int status;
    @Shadow private ResourceLocation teaFluidId;
    @Shadow public AnimationState boilingState;
    @Override public void kitchenhands$empty() {
        input = ItemStack.EMPTY;
        result = ItemStack.EMPTY;
        currentTick = -1;
        status = 0;
        teaFluidId = TeapotRecipeSerializer.EMPTY_TEA_FLUID;
        boilingState.stop();
    }

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    private void kitchenhands$stopBoilingWhenEmptied(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (status != 2) boilingState.stop();
    }
}
