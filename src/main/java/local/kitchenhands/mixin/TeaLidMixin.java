package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.model.TeapotModel;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.block.TeapotBlockEntityRender;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import local.kitchenhands.TeaPour;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TeapotBlockEntityRender.class, remap = false)
abstract class TeaLidMixin {
    @Shadow @Final private TeapotModel model;

    @Inject(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V", at = @At("TAIL"))
    private void kitchenhands$liquid(TeapotBlockEntity tea, float tick, PoseStack poses, MultiBufferSource buffers,
                                     int light, int overlay, CallbackInfo ci) {
        TeaPour.drawLiquid(tea, poses, buffers, light);
        var serving=TeaPour.atStove(tea);
        if (serving!=null) serving.cup(poses,buffers,light);
    }

    @Redirect(method = "render(Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/client/model/TeapotModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"))
    private void kitchenhands$lift(TeapotModel kettleModel, PoseStack nativePose, VertexConsumer out, int packedLight, int packedOverlay,
                                    TeapotBlockEntity tea, float tick, PoseStack poses, MultiBufferSource buffers, int light, int overlay) {
        float amount = TeaPour.lidOpening(tea);
        // The renderer resets all parts at the start of each teapot, before applying its native boiling pose.
        var top = model.root().getChild("top");
        int direction = TeaPour.lidDirection(tea);
        float rest = amount * amount * (3 - 2 * amount);
        // Lift clear of the mouth, then rest the inner edge on the six-pixel rim.
        top.y -= 1.70f * rest + 1.15f * net.minecraft.util.Mth.sin(net.minecraft.util.Mth.PI * amount);
        top.z += direction * 5.7f * rest;
        top.xRot += direction * 0.7854f * rest;
        TeaPour.locateLid(tea, kettleModel);
        var serving=TeaPour.atStove(tea);
        if (serving==null) kettleModel.renderToBuffer(nativePose,out,packedLight,packedOverlay);
        else serving.model(kettleModel,nativePose,out,packedLight,packedOverlay);
    }
}
