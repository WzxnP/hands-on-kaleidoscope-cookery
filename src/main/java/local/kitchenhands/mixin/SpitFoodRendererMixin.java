package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ShawarmaSpitBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.ShawarmaSpitBlockEntityRender;
import com.mojang.blaze3d.vertex.PoseStack;
import local.kitchenhands.SpitFoodPicking;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShawarmaSpitBlockEntityRender.class)
public abstract class SpitFoodRendererMixin {
    @Unique private SpitFoodPicking.Frame kitchenhands$frame;

    @Inject(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/ShawarmaSpitBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"), remap = false)
    private void kitchenhands$start(ShawarmaSpitBlockEntity spit, float partialTick, PoseStack poses,
                                     MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        kitchenhands$frame = SpitFoodPicking.begin(spit, poses);
    }

    @Inject(method = "renderItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;renderStatic(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;IILcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/level/Level;I)V"), remap = false)
    private void kitchenhands$piece(ShawarmaSpitBlockEntity spit, PoseStack poses, MultiBufferSource buffers,
                                     int light, int overlay, ItemStack stack, ItemRenderer renderer, CallbackInfo ci) {
        if (kitchenhands$frame != null) kitchenhands$frame.add(poses);
    }
}
