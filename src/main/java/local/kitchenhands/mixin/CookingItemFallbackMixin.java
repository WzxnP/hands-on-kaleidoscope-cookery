package local.kitchenhands.mixin;

import local.kitchenhands.NativeCookingUse;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
abstract class CookingItemFallbackMixin {
    // Vanilla reaches ItemStack.useOn only after the right-click hooks and block interaction declined.
    // Both survival and creative have a call site here.
    @Inject(method = "performUseItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"),
            cancellable = true)
    private void kitchenhands$rejectPlacement(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                             CallbackInfoReturnable<InteractionResult> result) {
        if (NativeCookingUse.refuseItemFallback(hand, hit)) result.setReturnValue(InteractionResult.PASS);
    }
}
