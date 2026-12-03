package local.kitchenhands.mixin;

import com.pockyl.diegesis.impl.client.focus.FocusScreen;
import local.kitchenhands.WorkSurface;
import local.kitchenhands.KitchenBar;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FocusScreen.class, remap = false)
abstract class StationPointerMixin {
    @Redirect(method = "renderSlots", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;getItem(I)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack kitchenhands$drawerCount(Inventory inventory, int slot) {
        return KitchenBar.displayStack(slot, inventory.getItem(slot));
    }

    @Inject(method = "mouseMoved(DD)V", at = @At("TAIL"))
    private void kitchenhands$sampleHeldSpoon(double x, double y, CallbackInfo callback) {
        WorkSurface.pointerMoved(x, y);
    }
}
