package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.StockpotVisuals;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.impl.client.ClientStation;
import com.pockyl.diegesis.impl.client.scene.NodeInstance;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Local presentation of Cookery's actual broth, inventory and remaining portions. */
public final class StockpotContents implements StationBehavior {
    static final String VESSEL="soup_vessel";
    private static StockpotContents active, drawing;
    private final StationView view;
    private final BrothSurface broth=new BrothSurface();
    private final PouringVessel vessel=new PouringVessel();
    private final Matrix4f stationPose=new Matrix4f();
    private final Vector3f mouth=new Vector3f(8,7,8), from=new Vector3f(8,12,4);
    private StockpotBlockEntity pot;
    private SoupIngredients ingredients;
    private boolean initial=true, watching, captured;
    private ItemStack returned;
    private float pourAge=-1, nextRipple;

    StockpotContents(StationView view) { this.view=view; }
    @Override public void onSceneReady(StationView view) {
        view.node(VESSEL).ifPresent(n->n.setVisible(false));
    }
    @Override public void onOpen(StationView view) {
        if (!(view.level().getBlockEntity(view.pos()) instanceof StockpotBlockEntity stockpot)) return;
        pot=stockpot; active=this;
        ingredients=new SoupIngredients(view,pot.getInputs().size());
        frame(view,0);
    }
    @Override public void onClose(StationView view) {
        if (active==this) active=null;
        pot=null;
        view.node(VESSEL).ifPresent(n->n.setVisible(false));
    }
    public static void remainder(ItemStack stack) {
        if (Minecraft.getInstance().isSameThread() && active!=null && active.watching) active.returned=stack.copy();
    }
    static boolean use(StationView view,Vector3f at,ItemStack held,BooleanSupplier action) {
        var c=active;
        if (c==null || c.view!=view || c.pot==null) return action.getAsBoolean();
        var preview = KitchenBar.dropPreview(view);
        if (preview == null) c.from.set(Mth.clamp(at.x,2,14),12,Math.max(0,at.z-2));
        else c.from.set(preview.origin());
        if (c.pot.getStatus()!=0 || held.isEmpty()) return action.getAsBoolean();
        var full=held.copyWithCount(1);
        c.watching=true;
        c.returned=null;
        try {
            boolean used=action.getAsBoolean();
            if (used && c.pot.getStatus()==1 && c.returned!=null) {
                c.mouth.set(Mth.clamp(at.x,6,10),7,Mth.clamp(at.z,6,10));
                c.vessel.start(view,at,c.mouth,full,c.returned,preview);
                c.pourAge=c.nextRipple=0;
            }
            return used;
        } finally {
            c.watching=false;
            c.returned=null;
        }
    }
    private float fill() {
        if (pot.getStatus()==0) return 0;
        if (pourAge>=0) return Mth.clamp((pourAge-.50f)/vessel.flow,0,1);
        if (pot.getStatus()!=3) return 1;
        float y=pot.getSyrupUses()>0 ? .13f+pot.getSyrupUses()/30f : BrothSurface.FLOOR+
                (BrothSurface.TOP-BrothSurface.FLOOR)*pot.getTakeoutCount()/Math.max(1,Math.min(9,pot.getResult().getCount()));
        // Nine portions of syrup stand slightly above a pot of broth, still below the seven-pixel rim.
        return Math.max(0,(Math.min(y,6.9f/16)-BrothSurface.FLOOR)/(BrothSurface.TOP-BrothSurface.FLOOR));
    }
    @Override public void frame(StationView view,float dt) {
        if (pot==null || active!=this) return;
        dt=Mth.clamp(dt,0,.12f);
        if (pourAge>=0) {
            var node=view.node(VESSEL).orElseThrow();
            if (pot.getStatus()==0 || !vessel.frame(node,pourAge+=dt)) {
                pourAge=-1;
                vessel.strength=0;
                node.setVisible(false);
            } else if (vessel.strength>.1f && (nextRipple-=dt)<=0) {
                var hit=world(mouth);
                broth.ripple((float)hit.x*16,(float)hit.z*16,.78f);
                nextRipple=.17f;
            }
        }
        broth.update(pot.getSoupBaseId(),fill(),pot.getStatus()==2 && pot.hasHeatSource(view.level()),dt);
        ingredients.update(pot,broth,dt,initial,from,!pot.hasLid());
        initial=false;
    }
    private Vec3 world(Vector3f p) {
        return view.toWorld(p.x,p.y,p.z).subtract(Vec3.atLowerCornerOf(view.pos()));
    }
    static boolean filling(StationView v) {
        return active!=null && active.view==v && active.pourAge>=0 && active.pourAge<.7f+active.vessel.flow;
    }
    static float servingHeight(StockpotBlockEntity p,float nativeHeight) {
        return active!=null && active.pot==p ? active.broth.y()*16 : nativeHeight;
    }
    public static float bubbleOffset(double x,double y,double z) {
        var c=active;
        if (c==null || c.pot==null || !c.view.isFocused()) return Float.NaN;
        var pos=c.pot.getBlockPos();
        if (Math.abs(x-pos.getX()-.5)>.49 || Math.abs(z-pos.getZ()-.5)>.49 || Math.abs(y-pos.getY()-.375)>.08)
            return Float.NaN;
        if (c.broth.fraction()<.08f || c.pot.hasLid() || filling(c.view)) return Float.NEGATIVE_INFINITY;
        return c.broth.y()-.375f+.007f;
    }
    public static boolean surface(TextureAtlasSprite sprite,int tint) {
        if (drawing==null) return false;
        drawing.captured=true;
        drawing.broth.appearance(sprite,tint);
        return true;
    }
    public static float displayedBaseAmount() {
        return drawing==null ? -1 : drawing.broth.fraction();
    }
    public static boolean render(StockpotBlockEntity pot,float partial,PoseStack poses,MultiBufferSource buffers,int light,int overlay) {
        var c=active;
        if (c==null || c.pot!=pot || !c.view.isFocused()) return false;
        var state=StockpotLidMotion.liquidView(pot,pot.getBlockState());
        if (state.getValue(StockpotBlock.HAS_LID)) return true;
        var base=pot.getSoupBase();
        var renderer=base==null ? null : base.getRender();
        var visuals=Objects.requireNonNullElse(pot.visuals,StockpotVisuals.DEFAULT);
        c.captured=false;
        // Invoke the real base renderer once so fish, custom bases and recipe-provided sprites survive.
        if (renderer!=null && pot.getStatus()>0) {
            drawing=c;
            try {
                float y=c.broth.y();
                switch (pot.getStatus()) {
                    case 1 -> renderer.renderWhenPutIngredient(pot,partial,poses,buffers,light,overlay,y);
                    case 2 -> renderer.renderWhenCooking(pot,partial,poses,buffers,light,overlay,visuals.cookingTexture(),y);
                    case 3 -> renderer.renderWhenFinished(pot,partial,poses,buffers,light,overlay,visuals.finishedTexture(),y);
                }
            } finally { drawing=null; }
        }
        c.ingredients.draw(pot,c.broth,poses,buffers,light,overlay);
        if (c.captured || pot.getStatus()==0) c.broth.draw(poses,buffers,light);
        if (c.pourAge>=0 && c.view instanceof ClientStation station
                && c.view.node(VESSEL).orElse(null) instanceof NodeInstance node && node.isVisible()) {
            // The stockpot body is redrawn by its block-entity renderer when Diegesis hides
            // the block. Render the vessel in that same depth pass, next to its own stream.
            poses.pushPose();
            poses.mulPose(station.stationToWorld(c.stationPose).mul(node.matrix()));
            c.vessel.paint(poses,buffers,light);
            poses.popPose();
        }
        if (c.pourAge>=.5f && c.vessel.strength>0) {
            var at=c.world(c.mouth);
            int color=0xff000000 | (base==null ? 0x698bbb : base.getBubbleColor()) & 0xffffff;
            var stream=buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
            float y=c.captured ? c.broth.surfaceHeight((float)at.x,(float)at.z) : c.broth.y();
            TeaPour.drawStream(stream,poses.last(),c.world(c.vessel.spout),new Vec3(at.x,y,at.z),
                    .017f*c.vessel.strength,Math.min(1,(c.pourAge-.5f)/.13f),color,light);
        }
        return true;
    }
}
