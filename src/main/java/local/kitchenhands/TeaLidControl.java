package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.TeapotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.client.model.TeapotModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import com.pockyl.diegesis.impl.client.ClientStation;
import com.pockyl.diegesis.impl.client.focus.FocusController;
import com.pockyl.diegesis.impl.client.focus.FocusInput;
import com.pockyl.diegesis.impl.client.focus.Projector;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** Ray-pick the same native lid, bail and walls that were drawn, including the live boiling animation. */
final class TeaLidControl {
    private record Box(float x1, float y1, float z1, float x2, float y2, float z2) {}
    private record Pick(boolean lid, float distance) {}
    private static final Box[] LID = {
            new Box(-3, -0.25f, -3, 3, 1.75f, 3), new Box(-1, -1.25f, -1, 1, -0.25f, 1)
    };
    private static final Box[] HANDLE = {
            new Box(-3, -1.8125f, -1, 3, -0.8125f, 1),
            new Box(-4, -1.3125f, -1, -3, 3.6875f, 1), new Box(3, -1.3125f, -1, 4, 3.6875f, 1)
    };
    // Keep the open mouth clear. Clicking the exposed liquid leaves the pot on its heat source.
    private static final Box[] BODY = {
            new Box(-5.8333f,-3.5833f,-5,-3.8333f,2.4167f,5), new Box(2.1667f,-3.5833f,-5,4.1667f,2.4167f,5),
            new Box(-3.8333f,-3.5833f,-5,2.1667f,2.4167f,-3), new Box(-3.8333f,-3.5833f,3,2.1667f,2.4167f,5),
            new Box(4.1667f,-1.5833f,-1,6.1667f,-0.5833f,1), new Box(6.1667f,-1.5833f,-1,7.1667f,2.4167f,1),
            new Box(-7.8333f,-1.5833f,-1,-5.8333f,2.4167f,1), new Box(-8.8333f,-1.5833f,-1,-7.8333f,-0.5833f,1)
    };
    private final Matrix4f lid = new Matrix4f(), handle = new Matrix4f(), body = new Matrix4f();
    private final Matrix4f lidPose = new Matrix4f();
    private final Matrix4f scene = new Matrix4f();
    private final Vector3f origin = new Vector3f(), direction = new Vector3f();
    private final Vector2f interval = new Vector2f();
    private boolean ready;

    static void nodes(SceneDefinition.Builder scene) {
        scene.node(NodeDefinition.builder("tea_lid").notPickable().build());
        scene.node(NodeDefinition.builder("tea_handle").notPickable().build());
    }

    void reset() { ready = false; }

    void capture(StationView view, TeapotBlockEntity kettle, TeapotModel model) {
        if (!(view instanceof ClientStation station)) return;
        var pose = new PoseStack();
        pose.translate(0.5,1.5,0.5);
        pose.mulPose(Axis.ZN.rotationDegrees(180));
        pose.mulPose(Axis.YP.rotationDegrees(kettle.getBlockState().getValue(TeapotBlock.FACING).get2DDataValue()*90-180));
        var root = model.root();
        root.translateAndRotate(pose);
        pose.pushPose();
        root.getChild("top").translateAndRotate(pose);
        lidPose.set(pose.last().pose()).scale(1f/16);
        lid.set(lidPose).invert();
        pose.popPose();
        root.getChild("body").translateAndRotate(pose);
        body.set(pose.last().pose()).scale(1f/16).invert();
        root.getChild("body").getChild("stick").translateAndRotate(pose);
        handle.set(pose.last().pose()).scale(1f/16);
        station.stationToWorld(scene).invert();
        anchor(view,"tea_handle",handle,0,-1.3125f,0);
        handle.invert();
        ready = true;
        // The bail crosses the back half of the closed lid from some approaches. Locate an exposed
        // patch on its top for the scene anchor, including while the native boiling pose bobs.
        var eye = Projector.camera().subtract(Vec3.atLowerCornerOf(view.pos())).toVector3f();
        float nearest = Float.POSITIVE_INFINITY;
        var chosen = new Vector3f();
        for (int x = -2; x <= 2; x += 2) for (int z = -2; z <= 2; z += 2) {
            if (x == 0 && z == 0) continue;
            var at = lidPose.transformPosition(new Vector3f(x,-0.25f,z));
            float dist = eye.distance(at);
            if (dist >= nearest) continue;
            var ray = new Vector3f(at).sub(eye).div(dist);
            float block = Math.min(distance(handle,HANDLE,eye,ray),distance(body,BODY,eye,ray));
            if (block < dist - 0.004f) continue;
            nearest = dist;
            chosen.set(x,-0.25f,z);
        }
        anchor(view,"tea_lid",lidPose,chosen.x,chosen.y,chosen.z);
    }

    private void anchor(StationView view, String name, Matrix4f transform, float x, float y, float z) {
        var point = scene.transformPosition(transform.transformPosition(new Vector3f(x,y,z)));
        view.node(name).ifPresent(n -> n.moveTo(point.x,point.y,point.z,0));
    }

    private float distance(Matrix4f inverse, Box[] boxes, Vector3f eye, Vector3f ray) {
        return distance(inverse,boxes,eye,ray,0);
    }

    private float distance(Matrix4f inverse, Box[] boxes, Vector3f eye, Vector3f ray,float padding) {
        inverse.transformPosition(eye, origin);
        inverse.transformDirection(ray, direction);
        float nearest = Float.POSITIVE_INFINITY;
        for (var b : boxes) {
            if (Intersectionf.intersectRayAab(origin.x,origin.y,origin.z,direction.x,direction.y,direction.z,
                    b.x1-padding,b.y1-padding,b.z1-padding,b.x2+padding,b.y2+padding,b.z2+padding,interval)
                    && interval.y >= 0) nearest = Math.min(nearest, Math.max(0,interval.x));
        }
        return nearest;
    }

    // Pick a lane through the exposed rim using the native, animated lid and bail transforms.
    // Also check the sightline: a stream can pass behind a solid handle without intersecting it.
    Vector3f pourLane(StationView view, Vector3f mouth) {
        var eye = Projector.camera().subtract(Vec3.atLowerCornerOf(view.pos())).toVector3f();
        var base = Vec3.atLowerCornerOf(view.pos());
        var projectedMouth=Projector.toScreen(view.toWorld(8,mouth.y,8));
        var window = Minecraft.getInstance().getWindow();
        var lidBounds=screenBounds(lid,LID,base);
        var bailBounds=screenBounds(handle,HANDLE,base);
        float best = -Float.MAX_VALUE;
        var chosen = new Vector3f(0,0,-1);
        for (int i = 0; i < 16; i++) {
            float angle = i * (float)Math.PI / 8;
            var direction = new Vector3f((float)Math.cos(angle), 0, (float)Math.sin(angle));
            float score = 0;
            var lip=Projector.toScreen(view.toWorld(8+direction.x*7.0f,mouth.y+4.35f,8+direction.z*7.0f));
            var crown = Projector.toScreen(view.toWorld(8+direction.x*7.4f,mouth.y+7.5f,8+direction.z*7.4f));
            if (lip == null || crown == null || projectedMouth==null) continue;
            float height=window.getGuiScaledHeight(),width=window.getGuiScaledWidth();
            score += Math.min(clearance(lip,bailBounds),clearance(lip,lidBounds))/height*32;
            score += Math.min(clearance(crown,bailBounds),clearance(crown,lidBounds))/height*18;
            score += Math.abs(lip.x-projectedMouth.x)/height*22;
            score -= Math.max(0,height*.085f-crown.y)/height*130;
            score -= (Math.max(0,width*.41f-crown.x)+Math.max(0,crown.x-width*.93f))/height*140;
            Vector3f previous = null;
            for (int j = 0; j <= 10; j++) {
                float t = j / 10f;
                float radius = .45f + 6.55f*(1-(float)Math.sqrt(1-t));
                var p = view.toWorld(8+direction.x*radius,1.2f+9.4f*t,8+direction.z*radius).subtract(base).toVector3f();
                var sight = new Vector3f(p).sub(eye);
                float dist = sight.length();
                sight.div(dist);
                score -= .06f*dist;
                if (ready && (distance(lid,LID,eye,sight,.6f)<dist || distance(handle,HANDLE,eye,sight,.6f)<dist)) score -= 3;
                if (ready && distance(body,BODY,eye,sight)<dist) score -= 1;
                if (ready && previous != null) {
                    var along = new Vector3f(p).sub(previous);
                    float length = along.length();
                    along.div(length);
                    if (distance(lid,LID,previous,along,.35f)<=length || distance(handle,HANDLE,previous,along,.35f)<=length
                            || distance(body,BODY,previous,along,.10f)<=length) score -= 100;
                }
                previous = p;
            }
            if (score > best) { best = score; chosen.set(direction); }
        }
        // Aim near the centre so the downward arc crosses inside the copper rim even
        // when the first drops must travel all the way to the bottom of an empty kettle.
        mouth.set(8+.45f*chosen.x,mouth.y,8+.45f*chosen.z);
        return chosen.mul(6.55f/1.5f);
    }

    private Vector3f[] screenBounds(Matrix4f inverse,Box[] boxes,Vec3 base) {
        if (!ready) return null;
        var transform=new Matrix4f(inverse).invert();
        var min=new Vector3f(Float.POSITIVE_INFINITY);
        var max=new Vector3f(Float.NEGATIVE_INFINITY);
        for (var b:boxes) for (int i=0;i<8;i++) {
            var corner=transform.transformPosition(new Vector3f((i&1)==0?b.x1:b.x2,
                    (i&2)==0?b.y1:b.y2,(i&4)==0?b.z1:b.z2));
            var at=Projector.toScreen(base.add(new Vec3(corner)));
            if (at!=null) { min.x=Math.min(min.x,at.x); min.y=Math.min(min.y,at.y);
                max.x=Math.max(max.x,at.x); max.y=Math.max(max.y,at.y); }
        }
        return new Vector3f[]{min,max};
    }

    private static float clearance(Vector2f at,Vector3f[] bounds) {
        if (bounds==null) return 0;
        return Math.max(Math.max(bounds[0].x-at.x,at.x-bounds[1].x),
                Math.max(bounds[0].y-at.y,at.y-bounds[1].y));
    }

    private Pick pick(StationView view, Vec3 eye, Vector3f ray) {
        if (!ready) return null;
        var localEye = eye.subtract(Vec3.atLowerCornerOf(view.pos())).toVector3f();
        float a = distance(lid,LID,localEye,ray);
        float b = Math.min(distance(handle,HANDLE,localEye,ray),distance(body,BODY,localEye,ray));
        if (!Float.isFinite(Math.min(a,b))) return null;
        return new Pick(a <= b, Math.min(a,b));
    }

    static void press(ScreenEvent.MouseButtonPressed.Pre event) {
        var mc = Minecraft.getInstance();
        if (event.getButton() > 1 || mc.screen != event.getScreen() || !DiegesisClient.isStationScreen(mc.screen)
                || mc.player == null || !mc.player.getMainHandItem().isEmpty() || !FocusController.get().isInteractive()
                || FocusInput.get().isBusy()) return;
        var view = DiegesisClient.focusedStation().orElse(null);
        var control = view == null ? null : TeaPour.controls(view);
        if (control == null || KitchenBar.covers(view,event.getMouseX(),event.getMouseY())
                || StationPicking.overBook(view,event.getMouseX(),event.getMouseY())) return;
        var ray = Projector.rayAt(event.getMouseX(),event.getMouseY());
        var stove = TeaPour.focusedStove();
        if (stove != null && stove.pointed(ray.origin(),new Vec3(ray.direction()).normalize()) && stove.request(event.getButton()==1)) {
            event.setCanceled(true);
            return;
        }
        if (control.interact(view,ray.origin(),ray.direction(),event.getButton()==1)) event.setCanceled(true);
    }

    boolean surface(StationView view, Vector3f point, boolean alternate, BooleanSupplier use) {
        Vec3 eye = Projector.camera();
        var ray = view.toWorld(point.x,point.y,point.z).subtract(eye).normalize().toVector3f();
        if (interact(view,eye,ray,alternate)) return true;
        return !alternate || use.getAsBoolean();
    }

    private boolean interact(StationView view, Vec3 eye, Vector3f ray, boolean alternate) {
        var part = pick(view,eye,ray);
        var mc = Minecraft.getInstance();
        if (part == null || mc.player == null || mc.gameMode == null || !mc.player.canInteractWithBlock(view.pos(),0)
                || !(view.level().getBlockEntity(view.pos()) instanceof TeapotBlockEntity kettle)) return false;
        var stove = TeaPour.focusedStove();
        if (stove != null && stove.busy()) return true;
        if (part.lid && !alternate) return TeaPour.toggleLid(view);
        if (!alternate && !part.lid && TeaPour.lidOpening(kettle) > 0.25f && ray.y < -1e-5f) {
            float rim = (float)((view.pos().getY()+6.05/16-eye.y) / ray.y);
            double x = eye.x + ray.x*rim - view.pos().getX() - 0.5;
            double z = eye.z + ray.z*rim - view.pos().getZ() - 0.5;
            if (rim > 0 && rim < part.distance && Math.abs(x)<3f/16 && Math.abs(z)<3f/16) return true;
        }
        var at = eye.add(new Vec3(ray).scale(part.distance));
        // Empty-hand primary on the body/bail collects the actual kettle; the ready lid also accepts secondary.
        NativeCookingUse.use(mc.gameMode,mc.player,new BlockHitResult(at,Direction.UP,view.pos(),false),
                alternate && !(part.lid && kettle.getStatus()==2));
        return true;
    }
}
