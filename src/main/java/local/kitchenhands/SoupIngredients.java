package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacer;
import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacerReloadListener;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.DiegesisParticles;
import com.pockyl.diegesis.api.client.StationView;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Keeps each native ingredient slot in the same part of the pot across inventory syncs. */
final class SoupIngredients {
    private static final float FALL=.38f, SINK=.36f;
    private final ArrayList<Piece> pieces=new ArrayList<>();
    private final Piece[] slots;
    private final StationView view;
    private float clock, size=.30f;

    SoupIngredients(StationView view,int count) { this.view=view; slots=new Piece[count]; }

    private static final class Piece {
        final int slot;
        final ItemStack item;
        final Vector3f from;
        final float x,z;
        float age, leaving=-1, change=1;
        boolean cooked;
        Piece(int index,ItemStack stack,Vector3f start,boolean settled,boolean cooked) {
            slot=index; item=stack.copyWithCount(1); from=new Vector3f(start);
            float a=.35f+index*2.3999632f;
            float radius=index==0 ? .70f : 1.8f+.8f*(index%3);
            x=8+Mth.cos(a)*radius; z=8+Mth.sin(a)*radius;
            age=settled ? FALL+.5f : 0;
            this.cooked=cooked;
        }
    }
    void update(StockpotBlockEntity pot,BrothSurface broth,float dt,boolean initial,Vector3f from,boolean visible) {
        clock+=dt;
        int count=0;
        for (int i=0;i<slots.length;i++) {
            var stack=pot.getInputs().get(i);
            var old=slots[i];
            if (old!=null && !ItemStack.isSameItemSameComponents(old.item,stack)) {
                old.leaving=0; slots[i]=null;
            }
            if (stack.isEmpty()) continue;
            count++;
            if (slots[i]==null) {
                slots[i]=new Piece(i,stack,from,initial,pot.getStatus()>=2);
                pieces.add(slots[i]);
            }
            var piece=slots[i];
            if (piece.cooked!=(pot.getStatus()>=2)) {
                piece.cooked=pot.getStatus()>=2;
                piece.change=0;
            }
        }
        size=Mth.lerp((float)-Math.expm1(-6*dt),size,count<=2 ? .32f : count<=5 ? .25f : .20f);
        for (var it=pieces.iterator();it.hasNext();) {
            var p=it.next();
            float before=p.age;
            p.age+=dt; p.change=Math.min(1,p.change+dt/.46f);
            if (p.leaving>=0 && (p.leaving+=dt)>=SINK) { it.remove(); continue; }
            if (before<FALL && p.age>=FALL && visible && broth.fraction()>.025f) {
                var world=view.toWorld(p.x,0,p.z).subtract(Vec3.atLowerCornerOf(view.pos()));
                broth.ripple((float)world.x*16,(float)world.z*16,.82f);
                var base=pot.getSoupBase();
                int color=0xff000000 | (base==null ? 0x9dadbf : base.getBubbleColor()) & 0xffffff;
                view.spawnParticles(DiegesisParticles.SPLASH,new Vector3f(p.x,broth.y()*16,p.z),
                        new Vector3f(0,2.5f,0),.62f,4,color);
            }
        }
    }
    void draw(StockpotBlockEntity pot,BrothSurface broth,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        for (var p:pieces) {
            float k=Mth.clamp(p.age/FALL,0,1),ease=k*k*(3-2*k);
            float drift=Math.max(0,p.age-FALL);
            float x=p.x+.32f*Mth.sin(clock*.9f+p.slot*1.6f);
            float z=p.z+.26f*Mth.cos(clock*.7f+p.slot*2.1f);
            float y=broth.y()*16+.29f+.16f*Mth.sin(drift*3.5f+p.slot);
            float sink=Mth.clamp(p.leaving/SINK,0,1);
            y-=1.85f*sink+.90f*Mth.sin(Mth.PI*p.change);
            var at=view.toWorld(Mth.lerp(ease,p.from.x,x),Mth.lerp(k*k,p.from.y,y)+1.8f*Mth.sin(k*Mth.PI),
                            Mth.lerp(ease,p.from.z,z)).subtract(Vec3.atLowerCornerOf(view.pos()));
            boolean finished=p.change<.5f ? !p.cooked : p.cooked;
            var replace=ItemRenderReplacerReloadListener.INSTANCE;
            var model=ItemRenderReplacer.getModel(pot.getLevel(),p.item,finished ? replace.stockpotFinished() : replace.stockpotCooking());
            float scale=size*(.72f+.28f*ease)*(1-sink);
            poses.pushPose();
            poses.translate(at.x,at.y,at.z);
            poses.mulPose(Axis.YP.rotationDegrees(p.slot*137.5f+4*Mth.sin(clock+p.slot)));
            poses.mulPose(Axis.XP.rotationDegrees(-75-12*ease+5*Mth.sin(drift*2+p.slot)));
            poses.scale(scale,scale,scale);
            mc.getItemRenderer().render(p.item,ItemDisplayContext.FIXED,false,poses,buffers,light,overlay,model);
            poses.popPose();
        }
    }
}
