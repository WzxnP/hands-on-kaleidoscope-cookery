package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.api.client.render.ISoupBaseRender;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.soupbase.FluidSoupBaseRender;
import com.github.ysbbbbbb.kaleidoscopecookery.client.render.soupbase.SimpleSoupBaseRender;
import com.mojang.blaze3d.vertex.PoseStack;
import local.kitchenhands.StockpotContents;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value={FluidSoupBaseRender.class,SimpleSoupBaseRender.class},remap=false)
abstract class BrothSurfaceMixin {
    @Redirect(method={"renderWhenPutIngredient","renderWhenCooking","renderWhenFinished"},
            at=@At(value="INVOKE",target="Lcom/github/ysbbbbbb/kaleidoscopecookery/api/client/render/ISoupBaseRender;renderSurface(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V"))
    private void kitchenhands$broth(TextureAtlasSprite sprite,int color,PoseStack poses,MultiBufferSource buffers,int light,float height) {
        if (!StockpotContents.surface(sprite,color)) ISoupBaseRender.renderSurface(sprite,color,poses,buffers,light,height);
    }
}
