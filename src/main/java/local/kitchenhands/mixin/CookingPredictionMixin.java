package local.kitchenhands.mixin;

import local.kitchenhands.NativeCookingUse;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class CookingPredictionMixin {
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$rejectUnusedClick(Packet<?> packet, CallbackInfo callback) {
        if (packet instanceof ServerboundUseItemOnPacket use && NativeCookingUse.skipRejectedPacket(use)) {
            callback.cancel();
        }
    }
}
