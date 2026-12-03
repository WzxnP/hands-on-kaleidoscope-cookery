package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacer;
import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacerReloadListener;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;
import java.util.Map;
import java.util.WeakHashMap;

/** Contact heat belongs to each physical side of each ingredient. Visuals never change the recipe input. */
public final class PanSear {
    private static final Map<PotBlockEntity,PanSear> PANS=new WeakHashMap<>();
    private final float[] front,back;
    private final ItemStack[] inputs,cooked;
    final boolean[] flipped;
    final float[] yawOffset;
    private int status;

    private PanSear(int slots) {
        front=new float[slots];
        back=new float[slots];
        inputs=new ItemStack[slots];
        cooked=new ItemStack[slots];
        flipped=new boolean[slots];
        yawOffset=new float[slots];
    }

    static PanSear open(PotBlockEntity pot) {
        var sear=PANS.computeIfAbsent(pot,p->new PanSear(p.getInputs().size()));
        sear.sync(pot);
        return sear;
    }

    // Cookery replaces all ItemStack instances for routine timer packets. Match components, and
    // observe actual removals/reset packets even when a same-item replacement arrives in the same tick.
    public static void inputsChanged(PotBlockEntity pot) {
        if(pot.getLevel()==null || !pot.getLevel().isClientSide) return;
        var sear=PANS.get(pot);
        if(sear!=null) sear.sync(pot);
    }

    void sync(PotBlockEntity pot) {
        var stacks=pot.getInputs();
        boolean nextBatch=pot.getStatus()<status;
        status=pot.getStatus();
        for(int i=0;i<inputs.length;i++) {
            var stack=stacks.get(i);
            var previous=inputs[i];
            if(!nextBatch && previous!=null && ItemStack.isSameItemSameComponents(stack,previous)) continue;
            inputs[i]=stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
            flipped[i]=false;
            front[i]=back[i]=yawOffset[i]=0;
            cooked[i]=stack.isEmpty() ? ItemStack.EMPTY : cookedVariant(stack,pot.getLevel());
        }
    }

    static void tick(PotBlockEntity focused) {
        var mc=Minecraft.getInstance();
        var it=PANS.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();
            var pot=entry.getKey();
            if(pot==null || pot.isRemoved() || pot.getLevel()!=mc.level) { it.remove(); continue; }
            if(pot==focused) continue;
            var sear=entry.getValue();
            sear.sync(pot);
            if(pot.isEmpty()) { it.remove(); continue; }
            if(!mc.isPaused() && pot.getStatus()<2 && pot.getBlockState().getValue(PotBlock.HAS_OIL) && pot.hasHeatSource(mc.level)) {
                for(int i=0;i<sear.inputs.length;i++) if(!sear.inputs[i].isEmpty()) sear.heat(i,sear.flipped[i],.05f);
            }
        }
    }

    public static boolean renderWorldFace(PotBlockEntity pot,int slot,ItemStack item,PoseStack poses,
                                          MultiBufferSource buffers,int light,int overlay) {
        var sear=PANS.get(pot);
        if(sear==null || pot.getStatus()>=2 || sear.inputs[slot]==null
                || !ItemStack.isSameItemSameComponents(item,sear.inputs[slot])) return false;
        poses.pushPose();
        if(sear.flipped[slot]) poses.mulPose(Axis.XP.rotationDegrees(180));
        sear.render(slot,item,poses,buffers,light,overlay,pot.getLevel());
        poses.popPose();
        return true;
    }

    private static ItemStack cookedVariant(ItemStack stack,Level level) {
        var in=new SingleRecipeInput(stack);
        var recipes=level.getRecipeManager();
        return recipes.getRecipeFor(RecipeType.CAMPFIRE_COOKING,in,level)
                .map(r->r.value().assemble(in,level.registryAccess()))
                .or(()->recipes.getRecipeFor(RecipeType.SMELTING,in,level).map(r->r.value().assemble(in,level.registryAccess())))
                .filter(s->s.has(DataComponents.FOOD)).orElse(ItemStack.EMPTY);
    }

    void heat(int i,boolean flipped,float dt) {
        var down=flipped ? front : back;
        down[i]=Math.min(1,down[i]+dt/4.5f);
    }

    void render(int i,ItemStack raw,PoseStack poses,MultiBufferSource buffers,int light,int overlay,Level level) {
        var top=front[i]>=1 && !cooked[i].isEmpty() ? cooked[i] : raw;
        var bottom=back[i]>=1 && !cooked[i].isEmpty() ? cooked[i] : raw;
        float topTint=top==raw ? front[i] : 0, bottomTint=bottom==raw ? back[i] : 0;
        if(top==bottom && Math.abs(topTint-bottomTint)<.002f) {
            draw(top,poses,buffers,light,overlay,level,null,true,topTint);
            return;
        }
        // Follow the original upper face even through an edge-on pose. Testing the transformed normal
        // also accounts for the individual FIXED display transform of each real item model.
        var normal=poses.last().transformNormal(0,0,1,new Vector3f()).normalize();
        draw(top,poses,buffers,light,overlay,level,normal,true,topTint);
        draw(bottom,poses,buffers,light,overlay,level,normal,false,bottomTint);
    }

    private static void draw(ItemStack stack,PoseStack poses,MultiBufferSource buffers,int light,int overlay,
                             Level level,Vector3f normal,boolean front,float heat) {
        var model=ItemRenderReplacer.getModel(level,stack,ItemRenderReplacerReloadListener.INSTANCE.pot());
        // Custom renderers may emit unpartitioned geometry directly. Draw those once with their own renderer.
        if (model.isCustomRenderer() && !front) return;
        MultiBufferSource face=normal==null && heat<.002f || model.isCustomRenderer() ? buffers
                : layer->new Face(buffers.getBuffer(layer),normal,front,heat);
        Minecraft.getInstance().getItemRenderer().render(stack,ItemDisplayContext.FIXED,false,poses,face,light,overlay,model);
    }

    private record Face(VertexConsumer to,Vector3f axis,boolean front,float heat) implements VertexConsumer {
        @Override public void putBulkData(PoseStack.Pose pose,BakedQuad quad,float r,float g,float b,float a,
                                          int light,int overlay,boolean useQuadColor) {
            if(axis!=null) {
                var n=quad.getDirection();
                var m=pose.normal();
                float nx=n.getStepX(),ny=n.getStepY(),nz=n.getStepZ();
                float dot=axis.x*(m.m00()*nx+m.m10()*ny+m.m20()*nz)
                        +axis.y*(m.m01()*nx+m.m11()*ny+m.m21()*nz)
                        +axis.z*(m.m02()*nx+m.m12()*ny+m.m22()*nz);
                // Side walls accompany the lower face exactly once, including on generated sprites.
                if ((dot>.001f)!=front) return;
            }
            to.putBulkData(pose,quad,r*(1-.13f*heat),g*(1-.34f*heat),b*(1-.43f*heat),a,light,overlay,useQuadColor);
        }
        @Override public VertexConsumer addVertex(float x,float y,float z){to.addVertex(x,y,z);return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){to.setColor(r,g,b,a);return this;}
        @Override public VertexConsumer setUv(float u,float v){to.setUv(u,v);return this;}
        @Override public VertexConsumer setUv1(int u,int v){to.setUv1(u,v);return this;}
        @Override public VertexConsumer setUv2(int u,int v){to.setUv2(u,v);return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){to.setNormal(x,y,z);return this;}
    }
}
