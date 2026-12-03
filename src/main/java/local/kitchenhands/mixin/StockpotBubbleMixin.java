package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.client.particle.StockpotParticle;
import com.mojang.blaze3d.vertex.VertexConsumer;
import local.kitchenhands.StockpotContents;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=StockpotParticle.class,remap=false)
abstract class StockpotBubbleMixin extends TextureSheetParticle {
    protected StockpotBubbleMixin(ClientLevel level,double x,double y,double z) { super(level,x,y,z); }
    @Override public void render(VertexConsumer out,Camera camera,float tick) {
        float offset=StockpotContents.bubbleOffset(x,y,z);
        if (Float.isNaN(offset)) { super.render(out,camera,tick); return; }
        if (!Float.isFinite(offset)) return;
        double now=y, prior=yo;
        float size=quadSize,opacity=alpha;
        y+=offset; yo+=offset;
        quadSize*=.25f; alpha*=.58f;
        try { super.render(out,camera,tick); }
        finally { y=now; yo=prior; quadSize=size; alpha=opacity; }
    }
}
