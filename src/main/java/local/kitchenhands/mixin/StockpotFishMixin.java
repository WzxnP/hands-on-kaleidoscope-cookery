package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.client.render.soupbase.MobSoupBaseRender;
import com.mojang.blaze3d.vertex.PoseStack;
import local.kitchenhands.StockpotContents;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value=MobSoupBaseRender.class,remap=false)
abstract class StockpotFishMixin {
    @Redirect(method="renderInputEntity",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void kitchenhands$releaseFromBucket(EntityRenderDispatcher renderer,Entity mob,double x,double y,double z,
                                                float yaw,float tick,PoseStack poses,MultiBufferSource buffers,int light) {
        float amount=StockpotContents.displayedBaseAmount();
        if (amount<0 || amount>=.998f) {
            renderer.render(mob,x,y,z,yaw,tick,poses,buffers,light);
            return;
        }
        float size=Mth.clamp((amount-.22f)/.46f,0,1);
        if (size<=0) return;
        // Native mob bases have a half-scale parent transform. Follow the rising broth beneath the rim.
        poses.pushPose();
        poses.translate(x,Mth.lerp(amount,Math.max(.245,y-.48),y),z);
        poses.scale(size,size,size);
        renderer.render(mob,0,0,0,yaw,tick,poses,buffers,light);
        poses.popPose();
    }
}
