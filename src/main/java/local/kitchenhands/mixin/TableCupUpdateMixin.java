package local.kitchenhands.mixin;

import local.kitchenhands.TableCupDisplay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class TableCupUpdateMixin {
    @Inject(method="sendBlockUpdated", at=@At("HEAD"))
    private void kitchenhands$tableChange(BlockPos pos, BlockState before, BlockState after, int flags, CallbackInfo ci) {
        TableCupDisplay.changed(pos,before,after);
    }
}
