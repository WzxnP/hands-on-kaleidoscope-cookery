package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.PotBlockEntityRender;
import com.mojang.blaze3d.vertex.PoseStack;
import local.kitchenhands.PanStirring;
import local.kitchenhands.PanSear;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PotBlockEntityRender.class, remap = false)
abstract class PanFoodRendererMixin {
    @Inject(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/PotBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V", at = @At("HEAD"), cancellable = true)
    private void kitchenhands$drawIngredients(PotBlockEntity pot, float partialTick, PoseStack poses,
                                               MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (PanStirring.render(pot, poses, buffers, light, overlay)) ci.cancel();
    }

    @Redirect(method="renderItem",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/ItemRenderer;render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V"))
    private void kitchenhands$restingFace(ItemRenderer renderer,ItemStack item,ItemDisplayContext context,
                                          boolean left,PoseStack poses,MultiBufferSource buffer,int light,int overlay,BakedModel model,
                                          PotBlockEntity pot,PoseStack nativePose,MultiBufferSource nativeBuffer,int nativeLight,int nativeOverlay,
                                          RandomSource random,int slot,long time,PotBlockEntity.StirFryAnimationData animation,ItemRenderer nativeRenderer,ItemStack nativeItem) {
        if(!PanSear.renderWorldFace(pot,slot,item,poses,buffer,light,overlay))
            renderer.render(item,context,left,poses,buffer,light,overlay,model);
    }
}
