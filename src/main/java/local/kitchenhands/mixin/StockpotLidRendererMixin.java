package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.StockpotBlockEntityRender;
import com.mojang.blaze3d.vertex.PoseStack;
import local.kitchenhands.StockpotLidMotion;
import local.kitchenhands.StockpotContents;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StockpotBlockEntityRender.class, remap = false)
abstract class StockpotLidRendererMixin {
    @Inject(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/StockpotBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$drawPot(StockpotBlockEntity pot, float partialTick, PoseStack poses,
                                     MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        StockpotLidMotion.render(pot, poses, buffers, light, overlay);
        if (StockpotContents.render(pot,partialTick,poses,buffers,light,overlay)) ci.cancel();
    }
    // Keep the original broth/ingredient renderer visible until the moving lid actually reaches the rim.
    @Redirect(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/StockpotBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/StockpotBlockEntity;getBlockState()Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState kitchenhands$liquidUnderMovingLid(StockpotBlockEntity pot) {
        return StockpotLidMotion.liquidView(pot, pot.getBlockState());
    }
}
