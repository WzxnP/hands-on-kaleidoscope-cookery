package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.container.TeapotInput;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.serializer.TeapotRecipeSerializer;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModRecipes;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.state.TankContents;
import com.pockyl.diegesis.impl.client.fx.LiquidSim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Diegesis' native 12x12 surface simulation, drawn inside the moving copper model's actual mouth. */
final class KettleLiquid {
    private static final int N=LiquidSim.GRID;
    private static final float MIN=4.88f, SPAN=6.24f;
    private static final Box INSIDE=new Box(new Vector3f(MIN,1.15f,MIN),new Vector3f(MIN+SPAN,5.52f,MIN+SPAN));
    private static final Matrix4f STILL=new Matrix4f();
    private static final ResourceLocation WATER=ResourceLocation.withDefaultNamespace("water");
    private static final ResourceLocation WATER_STILL=ResourceLocation.withDefaultNamespace("block/water_still");
    private final LiquidSim waves=new LiquidSim();
    private final float[] heights=new float[N*N];
    private final int[] shades=new int[N*N];
    private static final int RIPPLES=5;
    private final float[] ages=new float[RIPPLES],xs=new float[RIPPLES],zs=new float[RIPPLES],strengths=new float[RIPPLES];
    private int next;
    private TankContents contents=TankContents.EMPTY;
    private ResourceLocation fluid,texture=WATER_STILL,flowTexture=WATER_STILL;
    private int tint,sourceTint,lastStatus=-1,duration=1,fullServings=1;
    private float brewed;
    private float pulse,ringAge=4,impactX=0.5f,impactZ=0.5f,amplitude,previousAge,heatTime;
    private boolean milk;
    void update(TeapotBlockEntity pot,float dt,float age,float pourTime,float stream,Vec3 at) {
        int status=pot.getStatus();
        var id=pot.getTeaFluidId();
        if (id.equals(TeapotRecipeSerializer.EMPTY_TEA_FLUID) && status>0 && !pot.getResult().isEmpty()) id=WATER;
        boolean empty=id.equals(TeapotRecipeSerializer.EMPTY_TEA_FLUID);
        // The last portion may already be in the inventory while the open lid is still moving.
        boolean draining=empty && !contents.isEmpty() && waves.fraction()>.002f;
        if (!draining && !id.equals(fluid)) {
            fluid=id;
            contents=empty ? TankContents.EMPTY : TankContents.of(id,1000);
            var base=BuiltInRegistries.FLUID.get(id);
            var ext=IClientFluidTypeExtensions.of(base);
            texture=empty || ext.getStillTexture()==null ? WATER_STILL : ext.getStillTexture();
            flowTexture=empty || ext.getFlowingTexture()==null ? texture : ext.getFlowingTexture();
            sourceTint=0xff000000 | (base==Fluids.WATER ? BiomeColors.getAverageWaterColor(pot.getLevel(),pot.getBlockPos()) : ext.getTintColor()) & 0xffffff;
            milk=id.getPath().contains("milk");
            if (milk) sourceTint=0xfff4efe3;
            waves.restart();
            pulse=0;ringAge=4;java.util.Arrays.fill(strengths,0);
        }
        if (lastStatus!=status && status>0) {
            var recipe=pot.getLevel().getRecipeManager().getRecipeFor(ModRecipes.TEAPOT_RECIPE,
                    new TeapotInput(pot.getInput(),pot.getTeaFluidId()),pot.getLevel());
            duration=recipe.map(r->r.value().time()).orElse(2400);
            fullServings=Math.max(1,recipe.map(r->r.value().result().getCount()).orElse(4));
        }
        float target=empty ? 0 : 1;
        if (!draining) tint=sourceTint;
        if (draining && TeaPour.lidOpening(pot)>.02f) {
            var stove=TeaPour.atStove(pot);
            if (stove!=null && stove.busy()) target=waves.fraction();
        }
        if (!empty && age>=0) target=Mth.clamp((age-0.50f)/pourTime,0,1);
        if (status>0 && !pot.getResult().isEmpty()) {
            String drink=BuiltInRegistries.ITEM.getKey(pot.getResult().getItem()).getPath();
            float brewing=status==2 ? 1 : Mth.clamp((1-pot.getCurrentTick()/(float)Math.max(1,duration))/0.75f,0,1);
            brewing=brewing*brewing*(3-2*brewing);
            // Cookery synchronizes the timer every 23 ticks. Interpolate the colour and floating tea
            // together between those updates, including when opening an already brewed kettle.
            brewed=lastStatus<0 ? brewing : Mth.lerp((float)-Math.expm1(-4*dt),brewed,brewing);
            tint=FastColor.ARGB32.lerp(brewed,sourceTint,TeaCupLayout.color(drink));
            if (status==2) target=Math.min(1,pot.getResult().getCount()/(float)fullServings);
        } else brewed=0;
        lastStatus=status;
        ringAge+=dt;
        for (int i=0;i<RIPPLES;i++) ages[i]+=dt;
        boolean hot=status>0 && pot.hasHeatSource(pot.getLevel());
        waves.setEdgeBoil(hot ? 0.33f : 0);
        waves.update(dt,STILL,INSIDE,contents,target,0);
        if (stream>0.10f && age>0.59f) {
            pulse-=dt;
            if (pulse<=0) { strike(at,0.44f*stream); pulse=0.26f; }
        }
        float lastDrop=0.66f+pourTime;
        if (previousAge>0 && previousAge<lastDrop && age>=lastDrop) strike(at,0.39f);
        previousAge=age;
        if (hot && (heatTime-=dt)<=0) {
            float t=waves.clock();
            strike(new Vec3((8+1.25*Mth.sin(3.7f*t))/16,0,(8+1.45*Mth.cos(2.1f*t))/16),0.22f);
            heatTime=0.86f;
        }
    }
    void strike(Vec3 at,float strength) {
        impactX=Mth.clamp(((float)at.x*16-MIN)/SPAN,0,1);
        impactZ=Mth.clamp(((float)at.z*16-MIN)/SPAN,0,1);
        waves.impulse(impactX,impactZ,strength);
        amplitude=strength;
        ringAge=0;
        ages[next]=0;xs[next]=impactX;zs[next]=impactZ;strengths[next]=strength;
        next=(next+1)%RIPPLES;
    }
    float surface() { return Mth.lerp(waves.fraction(),1.18f,5.52f); }
    private float wave(float x,float z) {
        float d=(float)Math.hypot(x-impactX,z-impactZ);
        float front=(d-ringAge*1.28f)/0.105f;
        return Mth.clamp(waves.height(x,z)*0.33f, -0.28f,0.28f)
                +(ringAge<1.1f ? amplitude*0.30f*(float)Math.exp(-front*front-2.1f*ringAge) : 0);
    }
    void draw(TeapotBlockEntity pot,PoseStack poses,MultiBufferSource buffers,int light,Vec3 from,Vec3 hit,
              float age,float flow,float strength,boolean leafLanded) {
        if (contents.isEmpty()) return;
        var mc=Minecraft.getInstance();
        var atlas=mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        var pose=poses.last();
        float y=surface(),fraction=waves.fraction();
        if (fraction>0.002f) {
            var depth=buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
            drawInteriorTint(depth,pose,y,fraction,light);
            drawSplash(depth,pose,y,light);
        }
        if (leafLanded && !pot.getInput().isEmpty() && (pot.getStatus()<2 || brewed<.998f)) {
            var at=pot.getBlockPos();
            float time=waves.clock(),sunk=Mth.clamp(brewed*1.6f,0,1);
            sunk=sunk*sunk*(3-2*sunk);
            // KettleBehavior.steeping: the bag floats on entry, then sinks toward the native floor.
            float floating=1-sunk, size=.22f*(1-.30f*sunk);
            float depth=Mth.lerp(sunk,y+.05f,1.20f)+Mth.sin(time*1.1f)*.08f*floating;
            poses.pushPose();
            poses.translate(0.5+0.038*Math.sin(time*1.2+at.getX())*floating,depth/16,
                    0.5+0.032*Math.cos(time*1.4)*floating);
            poses.mulPose(Axis.YP.rotationDegrees(22+8*Mth.sin(time*0.9f)*floating));
            poses.mulPose(Axis.XP.rotationDegrees(-83+4*Mth.sin(time*1.7f)));
            poses.scale(size,size,size);
            mc.getItemRenderer().renderStatic(pot.getInput(),ItemDisplayContext.NONE,light,OverlayTexture.NO_OVERLAY,poses,buffers,pot.getLevel(),0);
            poses.popPose();
        }
        if (fraction>0.002f) {
            var out=buffers.getBuffer(RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
            var sprite=atlas.apply(texture);
            for (int z=0;z<N;z++) for (int x=0;x<N;x++) {
                float u=x/(N-1f),v=z/(N-1f),h=wave(u,v);
                int index=z*N+x;
                heights[index]=Mth.clamp(y+h,1.16f,5.74f)/16;
                float slope=wave(u+0.065f,v+0.035f)-wave(u-0.065f,v-0.035f);
                float perimeter=Math.max(Math.abs(u-.5f),Math.abs(v-.5f));
                float reflection=Mth.clamp(0.10f + Math.max(0,slope)*1.9f+0.15f*Math.max(0,h)
                        +0.18f*Mth.clamp((perimeter-.44f)/.06f,0,1),0,0.55f);
                int reflected=FastColor.ARGB32.lerp(reflection,tint,0xffedf5ff);
                int rgb=FastColor.ARGB32.lerp(Mth.clamp(0.19f+Math.max(0,-slope)*0.8f+(1-fraction)*0.12f,0,0.48f),reflected,0xff151a24);
                shades[index]=(rgb&0xffffff)|((milk ? 229 : 184)<<24);
            }
            for (int z=0;z<N-1;z++) for (int x=0;x<N-1;x++) {
                vertex(out,pose,sprite,x,z,light);vertex(out,pose,sprite,x,z+1,light);
                vertex(out,pose,sprite,x+1,z+1,light);vertex(out,pose,sprite,x+1,z,light);
            }
            drawRipples(out,pose,sprite,light);
        }
        float landingHeight = Mth.clamp(y + wave((float)(hit.x*16-MIN)/SPAN,
                (float)(hit.z*16-MIN)/SPAN),1.16f,5.74f);
        Vec3 to=new Vec3(hit.x,(landingHeight-.055f)/16,hit.z);
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        float elapsed=age-0.50f;
        if (elapsed>=0 && elapsed<=flow && strength>0.005f) {
            float k=Mth.clamp(elapsed/0.15f,0,1);
            drawFall(out,pose,atlas.apply(flowTexture),from,to,light,k,strength,age);
        } else if (elapsed>flow && elapsed<flow+0.16f) {
            float k=(elapsed-flow)/0.16f;
            var drop=from.lerp(to,k*k);
            drawFall(out,pose,atlas.apply(flowTexture),drop.add(0,0.015,0),drop.add(0,-0.014,0),light,1,0.40f,age);
        }
    }
    private void drawInteriorTint(VertexConsumer out,PoseStack.Pose pose,float y,float fraction,int light) {
        float low=1.17f/16,high=Math.max(low,(y-0.06f)/16);
        float a=(MIN+0.016f)/16,b=(MIN+SPAN-0.016f)/16;
        int deep=FastColor.ARGB32.lerp(milk ? 0.13f : 0.45f,tint,0xff111926);
        int bottom=FastColor.ARGB32.lerp(0.56f+0.42f*Mth.sqrt(fraction),0xff835643,deep);
        int top=FastColor.ARGB32.lerp(milk ? 0.86f : 0.68f,0xff754a37,tint);
        float[] x={a,b,b,a},z={a,a,b,b};
        for (int i=0;i<4;i++) solid(out,pose,x[i],low,z[i],bottom,light);
        for (int i=0;i<4;i++) {
            int j=(i+1)%4;
            solid(out,pose,x[i],low,z[i],bottom,light);solid(out,pose,x[j],low,z[j],bottom,light);
            solid(out,pose,x[j],high,z[j],top,light);solid(out,pose,x[i],high,z[i],top,light);
        }
    }
    private static void solid(VertexConsumer out,PoseStack.Pose pose,float x,float y,float z,int color,int light) {
        out.addVertex(pose,x,y,z).setColor(color).setUv(0.5f,0.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,0,1,0);
    }
    private void drawSplash(VertexConsumer out,PoseStack.Pose pose,float y,int light) {
        for (int i=0;i<RIPPLES;i++) {
            float strength=strengths[i],age=ages[i];
            if (strength<0.15f || age>=0.29f) continue;
            float t=age/0.29f,swell=Mth.sin(t*Mth.PI);
            int count=strength>0.37f ? 3 : 1;
            for (int k=0;k<count;k++) {
                float angle=2.399f*(i*3+k),radius=(0.4f+0.5f*k)*t;
                float x=(MIN+SPAN*xs[i]+Mth.cos(angle)*radius)/16;
                float z=(MIN+SPAN*zs[i]+Mth.sin(angle)*radius)/16;
                float r=(0.07f+strength*.05f)*swell/16;
                float h=(y+0.06f+(0.17f+strength*.68f)*swell)/16;
                int color=FastColor.ARGB32.lerp(0.71f,tint,0xffe9f8ff);
                solid(out,pose,x-r,h,z-r,color,light);solid(out,pose,x+r,h,z-r,color,light);
                solid(out,pose,x+r,h,z+r,color,light);solid(out,pose,x-r,h,z+r,color,light);
                color=FastColor.ARGB32.lerp(.30f,tint,0xffecf6ff);
                solid(out,pose,x-r,h-r,z,color,light);solid(out,pose,x+r,h-r,z,color,light);
                solid(out,pose,x+r,h+r,z,color,light);solid(out,pose,x-r,h+r,z,color,light);
            }
        }
    }
    private void drawRipples(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,int light) {
        for (int i=0;i<RIPPLES;i++) {
            float age=ages[i],strength=strengths[i];
            if (strength<0.08f || age>=0.83f) continue;
            float radius=0.039f+age*0.8f, width=0.007f+0.012f*strength;
            for (int j=0;j<24;j++) {
                float t0=2*Mth.PI*j/24,t1=2*Mth.PI*(j+1)/24;
                float u0=xs[i]+Mth.cos(t0)*radius,v0=zs[i]+Mth.sin(t0)*radius;
                float u1=xs[i]+Mth.cos(t1)*radius,v1=zs[i]+Mth.sin(t1)*radius;
                if (Math.min(Math.min(u0,v0),Math.min(u1,v1))<width ||
                        Math.max(Math.max(u0,v0),Math.max(u1,v1))>1-width) continue;
                float opacity=(0.44f+0.45f*strength)*(1-age/.83f)*(.66f+.34f*Mth.cos(t0-.74f));
                int color=FastColor.ARGB32.lerp(.65f,tint,0xffe7f5ff)&0xffffff | ((int)(opacity*255)<<24);
                crest(out,pose,sprite,u0-Mth.cos(t0)*width,v0-Mth.sin(t0)*width,color,light);
                crest(out,pose,sprite,u0+Mth.cos(t0)*width,v0+Mth.sin(t0)*width,color,light);
                crest(out,pose,sprite,u1+Mth.cos(t1)*width,v1+Mth.sin(t1)*width,color,light);
                crest(out,pose,sprite,u1-Mth.cos(t1)*width,v1-Mth.sin(t1)*width,color,light);
            }
        }
    }
    private void crest(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,float u,float v,int color,int light) {
        float y=Mth.clamp(surface()+wave(u,v),1.16f,5.74f)+0.043f;
        out.addVertex(pose,(MIN+SPAN*u)/16,y/16,(MIN+SPAN*v)/16).setColor(color)
                .setUv(sprite.getU(0.1f+0.79f*u),sprite.getV(0.08f+0.82f*v))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
    }
    private void vertex(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,int x,int z,int light) {
        int i=z*N+x;
        float u=x/(N-1f),v=z/(N-1f);
        out.addVertex(pose,(MIN+SPAN*u)/16,heights[i],(MIN+SPAN*v)/16).setColor(shades[i])
                .setUv(sprite.getU(0.10f+0.79f*u),sprite.getV(0.08f+0.82f*v)).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,0,1,0);
    }
    private void drawFall(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,Vec3 from,Vec3 to,
                          int light,float head,float strength,float age) {
        Vec3 prev=from;
        float radius=(milk ? 0.016f : 0.0145f)*strength;
        for (int i=1;i<=8;i++) {
            float t=i*head/8f;
            var now=new Vec3(Mth.lerp(t,from.x,to.x),Mth.lerp(t*t,from.y,to.y),Mth.lerp(t,from.z,to.z));
            float nextV=0.03f+0.93f*((i*0.095f-age*0.9f+100)%1);
            for (int f=0;f<4;f++) {
                int j=(f+1)%4;
                int color=FastColor.ARGB32.lerp(f==0 ? 0.23f : f==1 ? 0.08f : 0.02f,sourceTint,0xfff6f9ff);
                corner(out,pose,sprite,prev,radius,f,0.15f,nextV,color,light);
                corner(out,pose,sprite,prev,radius,j,0.48f,nextV,color,light);
                corner(out,pose,sprite,now,radius,j,0.48f,Math.min(0.99f,nextV+0.10f),color,light);
                corner(out,pose,sprite,now,radius,f,0.15f,Math.min(0.99f,nextV+0.10f),color,light);
            }
            prev=now;
        }
    }
    private static void corner(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,Vec3 p,float r,int f,float u,float v,int color,int light) {
        out.addVertex(pose,(float)p.x+(f==0||f==3?-r:r),(float)p.y,(float)p.z+(f<2?-r:r)).setColor(color)
                .setUv(sprite.getU(u),sprite.getV(v)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
    }
}
