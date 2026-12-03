package local.kitchenhands.mixin;

import com.pockyl.diegesis.impl.client.focus.FocusInput;
import local.kitchenhands.KitchenBar;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.joml.Vector3f;
import com.pockyl.diegesis.impl.client.anim.Spring;
import com.pockyl.diegesis.impl.client.ClientStation;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = FocusInput.class, remap = false)
abstract class StationCarryMixin {
    @Shadow @Final private Spring carry;
    @Shadow @Final private Vector3f carryTarget;
    @Shadow private double mouseX, mouseY;

    @Inject(method = "mayGoOver", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$stayAtDrawer(CallbackInfoReturnable<Boolean> callback) {
        if (KitchenBar.blocksEdgeNavigation(mouseX,mouseY)) callback.setReturnValue(false);
    }

    @Inject(method = "updateCarry", at = @At(value = "INVOKE",
            target = "Lcom/pockyl/diegesis/impl/client/anim/Spring;update(Lorg/joml/Vector3fc;F)Lorg/joml/Vector3fc;"))
    private void kitchenhands$settleOverTray(ClientStation station,float dt,boolean carrying,CallbackInfo ci) {
        if (carrying && KitchenBar.aimTray(carryTarget,mouseX,mouseY)) carry.setHalfLife(0.045f);
    }

    // Cookery consumes from the main hand. Let Diegesis draw the reserved unit without putting
    // a second item on the real menu cursor or reporting it as a new inventory gain.
    @Redirect(method = {"carried", "frameFromRenderer", "updateCarry"}, at = @At(value = "INVOKE",
            target = "Lcom/pockyl/diegesis/impl/client/focus/FocusInput;carriedStack()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack kitchenhands$drawCarry() {
        var player = Minecraft.getInstance().player;
        if (player == null) return ItemStack.EMPTY;
        var real = player.containerMenu.getCarried();
        return real.isEmpty() ? KitchenBar.carried() : real;
    }
}
