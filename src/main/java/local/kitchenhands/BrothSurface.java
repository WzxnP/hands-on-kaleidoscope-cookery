package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.state.TankContents;
import com.pockyl.diegesis.impl.client.fx.LiquidSim;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Cookery's soup sprites on Diegesis' moving liquid surface inside the native 10-pixel rim. */
final class BrothSurface {
    private static final int GRID=LiquidSim.GRID;
    static final float FLOOR=2.04f/16, TOP=0.38f;
    private static final Box INSIDE=new Box(new Vector3f(3,FLOOR*16,3),new Vector3f(13,TOP*16,13));
    private static final Matrix4f STILL=new Matrix4f();
    private final LiquidSim waves=new LiquidSim();
    private final float[] heights=new float[GRID*GRID];
    private TankContents contents=TankContents.EMPTY;
    private ResourceLocation base;
    private TextureAtlasSprite surface, previous;
    private int color, previousColor;
    private float reveal, priorTarget;

    void update(ResourceLocation id, float target, boolean hot, float dt) {
        if (!id.equals(base)) {
            base=id;
            contents=TankContents.of(id,1000);
        }
        if (target<priorTarget-.03f) waves.holdLevel(0.12f,0.30f);
        priorTarget=target;
        waves.setEdgeBoil(hot ? .4f : 0);
        waves.update(dt,STILL,INSIDE,contents,target,hot ? 0.20f : 0);
        reveal=Math.min(1,reveal+dt/0.55f);
        if (reveal>=1) previous=null;
        if (target<=0 && fraction()<.002f) surface=previous=null;
    }
    void appearance(TextureAtlasSprite sprite, int tint) {
        if (sprite==surface && tint==color) return;
        previous=surface;
        previousColor=color;
        surface=sprite;
        color=tint;
        reveal=previous==null ? 1 : 0;
    }
    float fraction() { return waves.fraction(); }
    float y() { return Mth.lerp(fraction(),FLOOR,TOP); }
    float surfaceHeight(float x,float z) {
        if (surface==null || fraction()<.002f) return FLOOR;
        float gx=Mth.clamp((x*16-3)/10,0,1)*(GRID-1);
        float gz=Mth.clamp((z*16-3)/10,0,1)*(GRID-1);
        int ix=Math.min((int)gx,GRID-2), iz=Math.min((int)gz,GRID-2);
        float u=gx-ix, v=gz-iz;
        int i=iz*GRID+ix;
        float a=heights[i], b=heights[i+GRID], c=heights[i+GRID+1], d=heights[i+1];
        return a+(c-a)*Math.min(u,v)+(u>v ? (d-a)*(u-v) : (b-a)*(v-u));
    }
    void ripple(float x,float z,float power) {
        waves.impulse(Mth.clamp((x-3)/10,0,1),Mth.clamp((z-3)/10,0,1),power);
    }
    void draw(PoseStack poses,MultiBufferSource buffers,int light) {
        if (surface==null || fraction()<.002f) return;
        for (int z=0;z<GRID;z++) for (int x=0;x<GRID;x++) {
            float wave=waves.height(x/(GRID-1f),z/(GRID-1f));
            // There is a one-pixel shelf at y=6 around the mouth. Keep the contact line in place.
            float edge=Math.min(1,Math.min(Math.min(x,z),Math.min(GRID-1-x,GRID-1-z))*.50f);
            heights[z*GRID+x]=Math.max(FLOOR,y()+Mth.clamp(wave,-.42f,.42f)*edge/16);
        }
        var out=buffers.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS));
        if (previous!=null) layer(out,poses.last(),previous,previousColor,0,light);
        int tinted=(color&0xffffff) | (Math.round(FastColor.ARGB32.alpha(color)*(previous==null ? 1 : reveal)
                *Mth.clamp(fraction()/.055f,0,1))<<24);
        layer(out,poses.last(),surface,tinted,previous==null ? 0 : 0.0004f,light);
    }
    private void layer(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,int rgba,float offset,int light) {
        for (int z=0;z<GRID-1;z++) for (int x=0;x<GRID-1;x++) {
            vertex(out,pose,sprite,x,z,rgba,offset,light);
            vertex(out,pose,sprite,x,z+1,rgba,offset,light);
            vertex(out,pose,sprite,x+1,z+1,rgba,offset,light);
            vertex(out,pose,sprite,x+1,z,rgba,offset,light);
        }
    }
    private void vertex(VertexConsumer out,PoseStack.Pose pose,TextureAtlasSprite sprite,int x,int z,int color,float offset,int light) {
        float u=x/(GRID-1f),v=z/(GRID-1f);
        out.addVertex(pose,(3+10*u)/16,heights[z*GRID+x]+offset,(3+10*v)/16)
                .setColor(color).setUv(sprite.getU(.625f*u),sprite.getV(.625f*v)).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose,0,1,0);
    }
}
