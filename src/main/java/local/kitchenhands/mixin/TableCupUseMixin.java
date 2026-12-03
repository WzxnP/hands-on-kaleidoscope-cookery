package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.EmptyCupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem;
import local.kitchenhands.TableCupSeats;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = {EmptyCupBlock.class, TeacupBlock.class}, remap = false)
abstract class TableCupUseMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$checkSeat(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<ItemInteractionResult> callback) {
        if (player instanceof ServerPlayer server && hand == InteractionHand.MAIN_HAND
                && stack.getItem() instanceof TeapotItem && TableCupSeats.reject(server, pos, state))
            callback.setReturnValue(ItemInteractionResult.CONSUME);
    }

    @Redirect(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean kitchenhands$rememberSeat(Level level, BlockPos at, BlockState next, ItemStack stack,
            BlockState old, Level originalLevel, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer owner && stack.getItem() instanceof TeapotItem)
            return TableCupSeats.setFromKettle(owner, server, at, next);
        return level.setBlockAndUpdate(at, next);
    }
}
