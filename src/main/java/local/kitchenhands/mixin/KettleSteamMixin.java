package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.client.particle.CookingParticle;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.client.DiegesisClient;
import local.kitchenhands.TeaPour;
import local.kitchenhands.TeaServing;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=CookingParticle.class,remap=false)
abstract class KettleSteamMixin extends TextureSheetParticle {
    @Unique private double kitchenhands$sourceX,kitchenhands$sourceY,kitchenhands$sourceZ;
    protected KettleSteamMixin(ClientLevel level,double x,double y,double z) { super(level,x,y,z); }
    @Inject(method="<init>",at=@At("RETURN"))
    private void kitchenhands$source(ClientLevel level,double x,double y,double z,double vx,double vy,double vz,SpriteSet sprites,CallbackInfo ci) {
        kitchenhands$sourceX=x;
        kitchenhands$sourceY=y;
        kitchenhands$sourceZ=z;
    }
    @Override public void render(VertexConsumer out,Camera camera,float partial) {
        if (TeaPour.closeUpSteam(kitchenhands$sourceX,kitchenhands$sourceY,kitchenhands$sourceZ)) return;
        boolean small=TeaServing.nearPouringCup(kitchenhands$sourceX,kitchenhands$sourceY,kitchenhands$sourceZ);
        var station=DiegesisClient.focusedStation().orElse(null);
        if (station!=null && station.isFocused() && station.type().id().getNamespace().equals("kitchenhands")
                && station.type().id().getPath().equals("pot")) {
            var pos=station.pos();
            double dy=kitchenhands$sourceY-pos.getY();
            small |= dy>=0 && dy<=0.65 && Math.abs(kitchenhands$sourceX-pos.getX()-.5)<.55
                    && Math.abs(kitchenhands$sourceZ-pos.getZ()-.5)<.55;
        }
        if (!small) { super.render(out,camera,partial); return; }
        float original=quadSize;
        quadSize*=.31f;
        try { super.render(out,camera,partial); }
        finally { quadSize=original; }
    }
}
