package local.kitchenhands.mixin;

import local.kitchenhands.TableCupSeats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class TableCupChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void kitchenhands$tableChanged(BlockPos pos, BlockState state, boolean moving,
            CallbackInfoReturnable<BlockState> callback) {
        var old = callback.getReturnValue();
        if (old != null && old != state) TableCupSeats.changed((LevelChunk)(Object)this, pos, old, state);
    }
}
