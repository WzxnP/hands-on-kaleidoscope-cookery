package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import local.kitchenhands.PanSear;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=PotBlockEntity.class,remap=false)
abstract class PanInputsMixin {
    @Inject(method="loadAdditional",at=@At("TAIL"))
    private void kitchenhands$afterSync(CompoundTag tag,HolderLookup.Provider registries,CallbackInfo ci) {
        PanSear.inputsChanged((PotBlockEntity)(Object)this);
    }

    @Inject(method="reset",at=@At("TAIL"))
    private void kitchenhands$afterReset(CallbackInfo ci) {
        PanSear.inputsChanged((PotBlockEntity)(Object)this);
    }

    @Inject(method="removeIngredient",at=@At("RETURN"))
    private void kitchenhands$afterRemoval(Level level,LivingEntity user,CallbackInfoReturnable<Boolean> ci) {
        if(ci.getReturnValueZ()) PanSear.inputsChanged((PotBlockEntity)(Object)this);
    }
}
