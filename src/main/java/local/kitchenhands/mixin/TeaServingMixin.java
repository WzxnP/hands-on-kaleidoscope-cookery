package local.kitchenhands.mixin;

import local.kitchenhands.TeaServing;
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
abstract class TeaServingMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$offerTea(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                      CallbackInfoReturnable<InteractionResult> callback) {
        if (TeaServing.before(player,hand,hit)) callback.setReturnValue(InteractionResult.CONSUME);
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void kitchenhands$showServedTea(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                           CallbackInfoReturnable<InteractionResult> callback) {
        TeaServing.after(callback.getReturnValue());
    }
}
