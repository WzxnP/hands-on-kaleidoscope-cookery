package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.ParticleStyle;
import com.pockyl.diegesis.api.client.StationView;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/** Hands-On Delight 1.8.0 PanOil and skillet contact effects, clipped to Cookery's 10-pixel pan floor. */
final class PanOil {
    private static final ResourceLocation FILM=ResourceLocation.fromNamespaceAndPath("kitchenhands","textures/block/oil_film.png");
    private static final ResourceLocation FAT=ResourceLocation.fromNamespaceAndPath("kitchenhands","pan_fat");
    private static final ResourceLocation POP=ResourceLocation.fromNamespaceAndPath("kitchenhands","oil_pop");
    private float amount,clock,spread;
    PanOil(boolean full) { spread=full ? 1 : 0; }
    float spread() { return spread; }

    static void register() {
        var sprites=new ArrayList<ResourceLocation>();
        for (int i=0;i<5;i++) sprites.add(ResourceLocation.fromNamespaceAndPath("diegesis","bubble_pop_"+i));
        DiegesisClient.registerParticle(POP,ParticleStyle.builder(sprites).color(0xe6f7c07a)
                .size(0.8f,1.3f).life(0.25f,0.5f).drag(1).grow(0.4f).pop().build());
        DiegesisClient.registerParticle(FAT,ParticleStyle.builder(ResourceLocation.withDefaultNamespace("drip_fall"))
                .color(0xffffe7a8).size(0.3f,0.45f).life(0.3f,0.6f).gravity(75).drag(0.05f).stretch().pop().build());
    }

    void frame(float dt,boolean hasOil,boolean visible,boolean frying) {
        clock+=dt;
        spread=visible && WokOilPour.reachedPan() ? Math.min(1,spread+dt/0.40f) : 0;
        amount=Mth.clamp(amount+(hasOil && frying ? dt/2.5f : -dt/1.5f),0,1);
    }

    static void landed(StationView view,float[] x,float[] z,List<ItemStack> items,float radius) {
        var rng=view.level().getRandom();
        var xAxis=view.toWorld(16,0,0).subtract(view.toWorld(0,0,0)).normalize();
        var zAxis=view.toWorld(0,0,16).subtract(view.toWorld(0,0,0)).normalize();
        var slots=new ArrayList<Integer>();
        for(int i=0;i<items.size() && slots.size()<4;i++) if(!items.get(i).isEmpty()) slots.add(i);
        if(slots.isEmpty()) return;
        for (int i=0;i<18;i++) {
            int slot=slots.get(rng.nextInt(slots.size()));
            float angle=rng.nextFloat()*Mth.TWO_PI;
            float rim=radius*(.85f+.30f*rng.nextFloat());
            float blockX=Mth.clamp(x[slot]+Mth.cos(angle)*rim,-4.98f,4.98f);
            float blockZ=Mth.clamp(z[slot]+Mth.sin(angle)*rim,-4.98f,4.98f);
            var spot=new Vector3f((float)(8+blockX*xAxis.x+blockZ*xAxis.z),1.35f,(float)(8+blockX*zAxis.x+blockZ*zAxis.z));
            if(i<10) {
                float yaw=rng.nextFloat()*Mth.TWO_PI, reach=4+rng.nextFloat()*4;
                view.spawnParticles(FAT,spot,new Vector3f(Mth.cos(yaw)*reach,8+rng.nextFloat()*6,Mth.sin(yaw)*reach),.1f,1,0);
            } else {
                view.spawnParticles(POP,spot,new Vector3f(0,.6f,0),.1f,1,0);
            }
        }
        var sizzle=BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.fromNamespaceAndPath("farmersdelight","block.skillet.add_food"))
                .orElse(SoundEvents.FIRE_EXTINGUISH);
        view.playSound(sizzle,"wok_body",0.55f,0.95f+rng.nextFloat()*0.15f);
    }

    void render(PoseStack poses,MultiBufferSource buffers,int light,float[] x,float[] z,List<ItemStack> items,float scale) {
        if (amount<=0) return;
        var vertices=buffers.getBuffer(RenderType.entityTranslucent(FILM));
        float half=scale*16*1.3f*0.5f*(0.55f+0.45f*Mth.sqrt(amount));
        for (int i=0;i<items.size();i++) {
            if (items.get(i).isEmpty()) continue;
            float x0=Math.max(-4.98f,x[i]-half),x1=Math.min(4.98f,x[i]+half);
            float z0=Math.max(-4.98f,z[i]-half),z1=Math.min(4.98f,z[i]+half);
            int alpha=Math.round(255*amount*(0.88f+0.12f*Mth.sin(clock*2.6f+i*1.9f)));
            float y=(1.22f+i*0.001f)/16;
            quad(vertices,poses.last(),x0,z0,y,x[i],z[i],half,alpha,light);
            quad(vertices,poses.last(),x0,z1,y,x[i],z[i],half,alpha,light);
            quad(vertices,poses.last(),x1,z1,y,x[i],z[i],half,alpha,light);
            quad(vertices,poses.last(),x1,z0,y,x[i],z[i],half,alpha,light);
        }
    }

    private static void quad(VertexConsumer out,PoseStack.Pose pose,float x,float z,float y,float cx,float cz,float half,int alpha,int light) {
        out.addVertex(pose,0.5f+x/16,y,0.5f+z/16).setColor(255,255,255,alpha)
                .setUv(0.5f+(x-cx)/(2*half),0.5f+(z-cz)/(2*half)).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,0,1,0);
    }
}
