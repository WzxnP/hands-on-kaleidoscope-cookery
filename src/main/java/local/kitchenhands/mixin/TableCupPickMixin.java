package local.kitchenhands.mixin;

import local.kitchenhands.TableCupDisplay;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClipContext.class)
abstract class TableCupPickMixin {
    @Shadow @Final private ClipContext.Block block;

    @Inject(method="getBlockShape", at=@At("RETURN"), cancellable=true)
    private void kitchenhands$cupOutlines(BlockState state, BlockGetter getter, BlockPos pos, CallbackInfoReturnable<VoxelShape> ci) {
        if (block != ClipContext.Block.OUTLINE || !(getter instanceof ClientLevel) || !TableCupDisplay.isTable(state)) return;
        var player = Minecraft.getInstance().player;
        if (player != null && player.getMainHandItem().getItem() instanceof TeapotItem)
            ci.setReturnValue(TableCupDisplay.outline(state,pos,ci.getReturnValue()));
    }
}
