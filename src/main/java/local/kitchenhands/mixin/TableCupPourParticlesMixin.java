package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.init.ModParticles;
import local.kitchenhands.TableCupDisplay;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class TableCupPourParticlesMixin {
    @Inject(method="handleParticleEvent", at=@At("HEAD"), cancellable=true)
    private void kitchenhands$cupPour(ClientboundLevelParticlesPacket message, CallbackInfo ci) {
        if (message.getCount()==4 && message.getMaxSpeed()==.02f && message.getParticle().getType()==ModParticles.COOKING.get()
                && TableCupDisplay.widePourPuffs(message.getX(),message.getY(),message.getZ())) ci.cancel();
    }
}
