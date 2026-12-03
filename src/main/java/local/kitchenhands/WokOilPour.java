package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.KitchenShovelItem;
import com.github.ysbbbbbb.kaleidoscopecookery.item.OilPotItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Displays Cookery's accepted onPlaceOil transaction with the source item the player actually used. */
final class WokOilPour implements StationBehavior {
    private static final String SOURCE="pan_oil_source", STREAM="pan_oil_stream";
    private static WokOilPour active;
    private final StationView view;
    private final PouringVessel vessel=new PouringVessel();
    private final Vector3f target=new Vector3f(), from=new Vector3f();
    private ItemStack portion=ItemStack.EMPTY;
    private float age=-1, startSize;
    private boolean liquid, shovel;

    WokOilPour(StationView view) { this.view=view; }
    static void nodes(SceneDefinition.Builder scene) {
        scene.node(NodeDefinition.builder(SOURCE).notPickable().build());
        scene.node(NodeDefinition.builder(STREAM).notPickable().build());
    }
    @Override public void onSceneReady(StationView v) {
        v.node(SOURCE).ifPresent(n->{n.setPainter(this::source); n.setVisible(false);});
        v.node(STREAM).ifPresent(n->{n.setPainter(this::stream); n.setVisible(false);});
    }
    @Override public void onOpen(StationView v) { active=this; age=-1; }
    @Override public void onClose(StationView v) { if (active==this) active=null; age=-1; }
    static boolean holdingShovel(StationView v) {
        return active!=null && active.view==v && active.age>=0 && active.shovel;
    }
    static boolean reachedPan() {
        return active==null || active.age<0 || active.age >= (active.liquid ? .61f : .30f);
    }
    static boolean use(StationView v,Vector3f at,ItemStack held,BooleanSupplier nativeUse) {
        var a=active;
        if (a==null || a.view!=v || held.isEmpty() || v.level().getBlockState(v.pos()).getValue(PotBlock.HAS_OIL))
            return nativeUse.getAsBoolean();
        var full=held.copyWithCount(1);
        var preview=KitchenBar.dropPreview(v);
        boolean used=nativeUse.getAsBoolean();
        var state=v.level().getBlockState(v.pos());
        if (!used || !state.hasProperty(PotBlock.HAS_OIL) || !state.getValue(PotBlock.HAS_OIL)) return used;
        a.shovel=KitchenShovelItem.hasOil(full);
        boolean jug=full.getItem() instanceof OilPotItem;
        a.liquid=jug || a.shovel;
        a.target.set(Mth.clamp(at.x,5.5f,10.5f),1.23f,Mth.clamp(at.z,5.5f,10.5f));
        if (a.liquid) {
            float hand=Minecraft.getInstance().player.getMainArm()==HumanoidArm.RIGHT ? -1 : 1;
            a.vessel.start(v,at,a.target,full,held,preview,new Vector3f(hand*.90f,0,-.44f),jug,a.shovel);
        } else {
            a.portion=full;
            if (preview==null) a.from.set(at.x,8.8f,at.z-2.6f); else a.from.set(preview.origin());
            a.startSize=preview==null ? 4.1f : preview.size()*1.08f;
        }
        a.age=0;
        return true;
    }
    @Override public void frame(StationView v,float dt) {
        if (age<0 || active!=this) return;
        var n=v.node(SOURCE).orElse(null);
        if (n==null) return;
        age+=Mth.clamp(dt,0,.1f);
        boolean visible;
        if (liquid) visible=vessel.frame(n,age);
        else {
            float t=Mth.clamp(age/.32f,0,1);
            n.moveTo(Mth.lerp(t,from.x,target.x),Mth.lerp(t*t,from.y,target.y)+.9f*Mth.sin(Mth.PI*t),
                    Mth.lerp(t,from.z,target.z),0);
            n.rotateTo(-40-45*t,0,15*(1-t),0);
            n.scaleTo(startSize*(1-Mth.clamp((age-.25f)/.19f,0,1)),0);
            visible=age<.44f;
        }
        n.setVisible(visible);
        v.node(STREAM).ifPresent(s->s.setVisible(liquid && visible && vessel.strength>.005f));
        if (!visible) age=-1;
    }
    private void source(PoseStack pose,MultiBufferSource buffers,int light) {
        if (liquid) vessel.paint(pose,buffers,light);
        else Minecraft.getInstance().getItemRenderer().renderStatic(portion,ItemDisplayContext.NONE,light,
                OverlayTexture.NO_OVERLAY,pose,buffers,Minecraft.getInstance().level,0);
    }
    private void stream(PoseStack pose,MultiBufferSource buffers,int light) {
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
        TeaPour.drawStream(out,pose.last(),new Vec3(vessel.spout),new Vec3(target),
                .15f*vessel.strength,Mth.clamp((age-.5f)/.11f,0,1),0xfff4c451,light);
    }
}
