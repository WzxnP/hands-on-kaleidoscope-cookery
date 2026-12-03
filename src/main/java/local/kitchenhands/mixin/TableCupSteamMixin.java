package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import local.kitchenhands.TableCupDisplay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=TeacupBlock.class, remap=false)
abstract class TableCupSteamMixin {
    @Inject(method="animateTick", at=@At("HEAD"), cancellable=true)
    private void kitchenhands$steam(BlockState state, Level level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (level instanceof ClientLevel && TableCupDisplay.steam(state,pos,random)) ci.cancel();
    }
}
