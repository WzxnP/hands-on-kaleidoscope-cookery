package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.TeapotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.model.TeapotModel;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModItems;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeacupItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.client.DiegesisParticles;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import java.util.ArrayDeque;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** KettleBehavior's lifted, tipped kettle and KettleCups' cup queue adapted to Cookery's own block model. */
public final class StoveKettle {
    private static final String CUP = "stove_tea_cup", SPOUT = "stove_tea_spout";
    private final StationView view;
    private final TeapotBlockEntity kettle;
    private final Vec3 origin;
    private final ArrayDeque<Cup> queue = new ArrayDeque<>();
    private final Matrix4f transform = new Matrix4f();
    private Cup current;
    private Vec3 cupAt = Vec3.ZERO, lip = Vec3.ZERO;
    private Vec3 lastLip = Vec3.ZERO;
    private float age, hold, tip, fill, flow, size, lastDrop, steamTimer, progress;
    private float landingAge = 1;
    private Vec3 cupFrom = Vec3.ZERO;
    private float bodyRise;
    private ServingCupModel cupModel;
    private int color;
    private boolean preview;
    private long lastRequest;
    private record Cup(ItemStack drink, boolean quick) {}

    StoveKettle(StationView view, TeapotBlockEntity kettle) {
        this.view=view;
        this.kettle=kettle;
        origin=Vec3.atLowerCornerOf(view.pos());
    }
    static boolean target(String name) { return CUP.equals(name) || SPOUT.equals(name); }
    static void nodes(SceneDefinition.Builder scene) {
        for (String name : new String[]{CUP,SPOUT})
            scene.node(NodeDefinition.builder(name).collider(new Box(new Vector3f(-2.6f,-1.8f,-2.6f),new Vector3f(2.6f,2.2f,2.6f))).build());
    }
    private boolean holdingCups() {
        var mc=Minecraft.getInstance();
        return mc.player!=null && (mc.player.getMainHandItem().is(ModItems.EMPTY_CUP.get())
                || mc.player.getMainHandItem().isEmpty() && mc.player.getInventory().countItem(ModItems.EMPTY_CUP.get())>0);
    }
    boolean busy() { return current!=null || !queue.isEmpty(); }
    float bodyRise() { return bodyRise; }
    public static Component pouringHint() {
        var stove=TeaPour.focusedStove();
        if (stove==null || !stove.busy()) return null;
        var next=stove.current!=null ? stove.current : stove.queue.peekFirst();
        return Component.translatable("kitchenhands.tea.serving",next.drink.getHoverName(),stove.queue.size()+(stove.current==null?0:1));
    }
    boolean request(boolean batch) {
        if (!holdingCups() || !KettleService.available()) return false;
        if (kettle.getStatus()!=2 || kettle.getResult().isEmpty()) {
            Minecraft.getInstance().player.displayClientMessage(Component.translatable("kitchenhands.tea.unready"),true);
            return true;
        }
        long now=Util.getMillis();
        if (now-lastRequest>=100) {
            lastRequest=now;
            KettleService.request(view.pos(),batch || Screen.hasShiftDown());
        }
        return true;
    }
    void confirm(ItemStack drink, int count) {
        if (!(drink.getItem() instanceof TeacupItem) || count<=0) return;
        // One queued cup per actual serving acknowledged by the server.
        for (int i=0;i<count;i++) queue.addLast(new Cup(drink.copyWithCount(1),count>1 || busy()));
    }
    private static float smooth(float k) {
        k=Mth.clamp(k,0,1);
        return k*k*(3-2*k);
    }
    private Vec3 local(float x,float y,float z) { return view.toWorld(x,y,z).subtract(origin); }
    boolean pointed(Vec3 eye, Vec3 ray) {
        if (!preview) return false;
        return onRay(eye,ray,lip.add(origin),1.8/16) || onRay(eye,ray,cupAt.add(origin).add(0,1.6/16,0),2.2/16);
    }
    private static boolean onRay(Vec3 eye, Vec3 ray, Vec3 at, double radius) {
        var delta=at.subtract(eye);
        double distance=ray.dot(delta);
        return distance>=0 && eye.add(ray.scale(distance)).distanceToSqr(at)<=radius*radius;
    }
    private Vec3 cupHome(Vec3 fallback) {
        float height = (float)fallback.y*16+3;
        return view.screenOn(.5f,.97f,height).map(p -> local(p.x,p.y,p.z)).orElse(fallback.add(0,3/16.,-7/16.));
    }

    private Matrix4f lifted(Direction spout, Vec3 toward, float raised, float tilt, float bounce) {
        float yaw = (float)Math.atan2(-toward.z,toward.x);
        float start = (float)Math.atan2(-spout.getStepZ(),spout.getStepX());
        float turn = Mth.wrapDegrees((yaw-start)*Mth.RAD_TO_DEG)*Mth.DEG_TO_RAD;
        float angle = (-55*tilt + 10*Mth.sin(Mth.PI*raised)*(1-tilt))*Mth.DEG_TO_RAD;
        float near = (float)(8-12*raised/Math.sqrt(2));
        Vec3 center = local(near,3.5f+7*raised+1.5f*Mth.sin(Mth.PI*raised),near);
        return new Matrix4f().translation((float)center.x,(float)center.y,(float)center.z)
                .rotateY(start+turn*raised).rotateZ(angle).rotateY(-start)
                .scale(Mth.lerp(raised,1,.6f)*(1+bounce)).translate(-.5f,-3.5f/16,-.5f);
    }
    private Vector3f toScene(Vec3 blockLocal) {
        var xAxis = local(16,0,8).subtract(local(0,0,8));
        var zAxis = local(8,0,16).subtract(local(8,0,0));
        var p = blockLocal.subtract(.5,0,.5);
        return new Vector3f(8+16*(float)p.dot(xAxis),16*(float)p.y,8+16*(float)p.dot(zAxis));
    }
    void frame(float dt) {
        var mc=Minecraft.getInstance();
        if (mc.player==null) return;
        preview=kettle.getStatus()==2 && !kettle.getResult().isEmpty() && holdingCups() && KettleService.available();
        if (current==null && !queue.isEmpty() && TeaPour.waitForLid(kettle)) return;
        boolean starting = false;
        if (current==null) {
            current=queue.pollFirst();
            if (current!=null) {
                starting = true;
                age=0;
                color=TeaCupLayout.color(BuiltInRegistries.ITEM.getKey(current.drink.getItem()).getPath());
            }
        }
        // KettleBehavior moves 12 model pixels toward the diagonal camera, lifts 7, and
        // turns the actual spout toward (-1,0,1). KettleCups seats the rim 1.6 px below it.
        Direction spout=kettle.getBlockState().getValue(TeapotBlock.FACING).getClockWise();
        Vec3 toward=local(7,0,9).subtract(local(8,0,8)).normalize();
        Vec3 restLip=new Vec3(.5+spout.getStepX()*.5,3.75/16,.5+spout.getStepZ()*.5);
        Vec3 tippedLip=new Vec3(lifted(spout,toward,1,1,0).transformPosition(restLip.toVector3f()));
        // Cookery's spout is 2.45 px lower than the original kettle's. At its full
        // 55 degree tilt this costs 1.2 px of outward reach. Let the stream span the gap.
        double reach=.6+.6*(6.2-3.75)*Math.sin(55*Mth.DEG_TO_RAD);
        Vec3 cupRim=tippedLip.add(toward.scale(reach/16)).add(0,-1.6/16,0);
        var drink = current == null ? kettle.getResult() : current.drink;
        if (drink.getItem() instanceof TeacupItem item) {
            var state=item.getBlock().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING,Direction.NORTH);
            var baked=mc.getBlockRenderer().getBlockModel(state);
            if (cupModel==null || cupModel.model!=baked)
                cupModel=new ServingCupModel(baked,BuiltInRegistries.ITEM.getKey(drink.getItem()).getPath(),true);
        }
        float fullHeight = cupModel==null ? 3.6f/16 : (float)cupModel.surface(Vec3.ZERO,1,1).y;
        // The reference glass is 5 pixels wide and drawn at 0.6 scale. Keep short, wide
        // Cookery cups at that scale too; stretching them to 3.6 pixels tall obscures the spout.
        float fullSize = Math.min(.6f,(3.6f/16)/Math.max(1f/16,fullHeight));
        Vec3 waiting=cupRim.add(0,-fullHeight*fullSize,0);
        if (starting) cupFrom=cupHome(waiting);
        cupAt=waiting;
        float beforeHold=hold;
        fill=flow=tip=progress=0;
        lastDrop=-1;
        size=fullSize;
        if (current==null) {
            hold=Math.max(0,hold-dt/0.22f);
        } else {
            float come=current.quick ? 0.16f : 0.26f;
            float tilt=current.quick ? 0.10f : 0.16f;
            float run=current.quick ? 0.45f : 0.80f;
            float go=current.quick ? 0.20f : 0.30f;
            float settle=come+tilt+run, leave=settle+tilt;
            if (age < come + tilt && age + dt >= come + tilt) KettleSounds.stream(view, CUP, current.quick);
            age+=dt;
            float arrive = Mth.clamp(age/come,0,1);
            float lift=1-(1-arrive)*(1-arrive);
            float away=smooth((age-leave)/go);
            hold=age<come ? Math.max(hold,lift) : queue.isEmpty() ? 1-away : 1;
            tip=age<settle ? smooth((age-come)/tilt) : 1-smooth((age-settle)/tilt);
            progress=Mth.clamp((age-come-tilt)/run,0,1);
            fill=TableTeaLeaves.fillAt(progress);
            flow=Math.min(1,progress/0.08f)*Math.min(1,(1-progress)/0.20f);
            cupAt=cupFrom.lerp(waiting,lift).lerp(cupHome(waiting),away)
                    .add(0,(1.5*Math.sin(Math.PI*lift)+3*Math.sin(Math.PI*away))/16,0);
            size=fullSize*Mth.lerp(lift,.55f,1)*Mth.lerp(away,1,.55f);
            float after=(age-settle)/tilt;
            if (after>=0 && after<1) lastDrop=after;
            if (progress>.82f && age-dt<=come+tilt+run*.82f) {
                view.spawnParticles(DiegesisParticles.STEAM,toScene(cupRim),new Vector3f(0,3,0),.4f,2,0x90ffffff);
            }
            if (age>=leave+go) current=null;
        }
        landingAge+=dt;
        if (beforeHold<=0 && hold>0) view.playSound(net.minecraft.sounds.SoundEvents.LANTERN_HIT,SPOUT,.3f,1.45f);
        if (beforeHold>0 && hold<=0) {
            landingAge=0;
            view.playSound(net.minecraft.sounds.SoundEvents.LANTERN_PLACE,SPOUT,.35f,1.3f);
        }
        float bounce=landingAge<.25f ? .08f*Mth.sin(Mth.PI*landingAge/.25f) : 0;
        transform.set(lifted(spout,toward,hold,tip,bounce));
        lip=new Vec3(transform.transformPosition(restLip.toVector3f()));
        if (flow>0) lastLip=lip;
        var lipScene=toScene(lip);
        var cupHit=toScene(cupRim.add(0,-1.2/16,0));
        steamTimer+=dt;
        if (hold<0.04f && kettle.getStatus()>0 && kettle.hasHeatSource(view.level()) && steamTimer>=0.48f) {
            steamTimer=0;
            view.spawnParticles(DiegesisParticles.STEAM,lipScene,new Vector3f(0,3,0),0.16f,1,0x65f2eee5);
        }
        view.node(CUP).ifPresent(n->{
            n.setEnabled(preview); n.setVisible(preview); n.moveTo(cupHit.x,cupHit.y,cupHit.z,0);
            n.setTooltip(preview && !busy() ? Component.translatable("kitchenhands.tea.stove_cup",kettle.getResult().getHoverName(),kettle.getResult().getCount()) : null);
        });
        view.node(SPOUT).ifPresent(n->{
            n.setEnabled(preview); n.setVisible(preview);
            n.moveTo(lipScene.x,lipScene.y,lipScene.z,0);
        });
    }

    /** Called in the native BER after its boiling pose. Only the kettle lifts off the stove. */
    public void model(TeapotModel model, PoseStack poses, VertexConsumer out,int light,int overlay) {
        var body=model.root().getChild("body");
        bodyRise=(body.getInitialPose().y-body.y)/16;
        if (hold<=0.0001f && landingAge>=.25f) {
            if (TeaPour.lidOpening(kettle)>0.001f) KettleInterior.render(model,poses,out,light,overlay);
            else model.renderToBuffer(poses,out,light,overlay);
            return;
        }
        var root=model.root();
        root.visible=false;
        try { model.renderToBuffer(poses,out,light,overlay); }
        finally { root.visible=true; }
        Direction facing=kettle.getBlockState().getValue(TeapotBlock.FACING);
        var nativePose=new Matrix4f().translation(0.5f,1.5f,0.5f).rotateZ(-Mth.PI)
                .rotateY((90*facing.get2DDataValue()-180)*Mth.DEG_TO_RAD);
        poses.pushPose();
        poses.mulPose(new Matrix4f(nativePose).invert().mul(transform).mul(nativePose));
        root.render(poses,out,light,overlay);
        poses.popPose();
    }

    public void cup(PoseStack poses, MultiBufferSource buffers,int light) {
        if ((!preview && current==null) || size<0.01f) return;
        var serving = current!=null ? current.drink : kettle.getResult();
        if (!(serving.getItem() instanceof TeacupItem cup)) return;
        if (cupModel==null) return;
        cupModel.draw(poses,buffers.getBuffer(Sheets.cutoutBlockSheet()),light,cupAt,size,current==null ? 0 : fill);
        if (current==null) return;
        var liquid=buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
        var surface=cupModel.surface(cupAt,size,fill);
        if (flow>0) TeaPour.drawStream(liquid,poses.last(),lip,surface,0.014f*flow,Math.min(1,progress/.08f),color,light);
        if (lastDrop>=0 && lastDrop<0.94f) {
            Vec3 drop=lastLip.lerp(surface,lastDrop*lastDrop);
            TeaPour.drawStream(liquid,poses.last(),drop.add(0,0.01,0),drop.add(0,-0.012,0),0.008f,1,color,light);
        }
        if (cup.getBlock() instanceof com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock tea) {
            var eye=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().subtract(origin);
            poses.pushPose();
            poses.translate(surface.x,surface.y,surface.z);
            poses.scale(size,size,size);
            TableTeaLeaves.surface(poses,buffers,light,Vec3.ZERO,fill,0,tea);
            if (flow>0) TableTeaLeaves.stream(poses,buffers,light,lip.subtract(surface).scale(1/size),Vec3.ZERO,
                    progress,tea,0,eye.subtract(surface).scale(1/size));
            poses.popPose();
        }
    }
}
