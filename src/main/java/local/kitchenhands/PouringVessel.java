package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.impl.client.focus.Projector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector3f;

/** Hands-On Delight KitchenMotions.Pour, shared by Cookery's broth and tea vessels. */
final class PouringVessel implements NodePainter {
    private static final float SIZE = 4.2f;
    private final Vector3f vesselFrom = new Vector3f(), middle = new Vector3f();
    private final Vector3f outlet = new Vector3f(), localLip = new Vector3f();
    final Vector3f spout = new Vector3f();
    float flow, strength;
    private float side, yaw, pitch, tilt, startSize;
    ItemStack stack = ItemStack.EMPTY;
    private ItemStack drained = ItemStack.EMPTY;

    void start(StationView view,Vector3f point, Vector3f mouth, ItemStack full, ItemStack remainder, KitchenBar.DropPreview preview) {
        // Pour from the hand-side of the open stockpot. Work in the actual camera's
        // horizontal axes so rotating the view never puts the bucket behind the rear rim.
        var origin=view.toWorld(8,mouth.y,8);
        var eye=Projector.camera().subtract(origin);
        double x=eye.dot(view.toWorld(24,mouth.y,8).subtract(origin));
        double z=eye.dot(view.toWorld(8,mouth.y,24).subtract(origin));
        var towardEye=new Vector3f((float)x,0,(float)z);
        if (towardEye.lengthSquared()<.0001f) towardEye.set(0,0,-1);
        towardEye.normalize();
        float side=Minecraft.getInstance().player.getMainArm()==HumanoidArm.RIGHT ? 1 : -1;
        var lane=new Vector3f(towardEye.z,0,-towardEye.x).mul(side*2.8f).fma(.65f,towardEye);
        start(view,point,mouth,full,remainder,preview,lane,false,false);
    }

    void start(StationView view,Vector3f point, Vector3f mouth, ItemStack full, ItemStack remainder, KitchenBar.DropPreview preview,
               Vector3f approach,boolean oilJug,boolean shovel) {
        stack = full.copyWithCount(1);
        drained = remainder.copy();
        boolean bucket = drained.is(Items.BUCKET) || full.getItem() instanceof net.minecraft.world.item.BucketItem;
        flow = bucket ? 0.80f : 0.55f;
        strength = 0;
        side = Minecraft.getInstance().player.getMainArm() == HumanoidArm.RIGHT ? -1 : 1;
        // The native oil-pot sprite has its spout on its left and handle on its right.
        // Turn the container around the opening when approached from the other hand.
        var origin=view.toWorld(8,mouth.y,8);
        var eye=Projector.camera().subtract(origin).normalize();
        double cameraX=eye.dot(view.toWorld(24,mouth.y,8).subtract(origin));
        double cameraZ=eye.dot(view.toWorld(8,mouth.y,24).subtract(origin));
        yaw=(float)Math.atan2(cameraX,cameraZ)*Mth.RAD_TO_DEG;
        pitch=-(float)Math.asin(Mth.clamp(eye.y,-1,1))*Mth.RAD_TO_DEG;
        // Cookery and vanilla draw these vessels as thin item sprites. Keep the broad
        // face readable even when the clearance lane points straight at the camera.
        float across=approach.x*Mth.cos(yaw*Mth.DEG_TO_RAD)-approach.z*Mth.sin(yaw*Mth.DEG_TO_RAD);
        side=Math.abs(across)>.15f ? Math.signum(across) : side;
        if (oilJug && side<0) { yaw+=180; pitch=-pitch; }
        tilt = oilJug ? 64 : shovel ? side*66 : side*(bucket ? 105 : 125);
        if (oilJug) localLip.set(-.46f,.055f,.02f);
        else if (shovel) localLip.set(-.28f,-.18f,.025f);
        else localLip.set(-side*(bucket ? .31f : .14f),bucket ? .24f : .40f,.025f);
        if (preview == null) vesselFrom.set(point.x + side * 4, 12, point.z - 3);
        else vesselFrom.set(preview.origin());
        startSize = preview == null ? SIZE*0.5f : preview.size()*1.08f;
        // On the kettle, stand the bucket beside the bail and arc the water back into the opening.
        // The kettle clearance solver supplies its full horizontal displacement.
        outlet.set(mouth).fma(1.5f,approach).add(0,oilJug || shovel ? 5.5f : 4.35f,0);
        middle.set(outlet).sub(lipOffset(tilt));
    }

    boolean frame(NodeView n, float age) {
        strength = 0;
        n.setVisible(true);
        if (age < 0.30f) {
            float k = smooth(age / 0.30f);
            place(n, new Vector3f(vesselFrom).lerp(middle, k).add(0, 2 * Mth.sin(Mth.PI * k), 0),
                    -side * 12 * k, Mth.lerp(k,startSize,SIZE));
        } else if (age < 0.50f) {
            place(n, middle, Mth.lerp(smooth((age - 0.30f) / 0.20f), -side * 12, tilt), SIZE);
        } else if (age < 0.50f + flow) {
            float elapsed = age - 0.50f, k = elapsed / flow;
            float angle = tilt + side * 9 * Mth.sin(Mth.PI*k);
            place(n, new Vector3f(outlet).sub(lipOffset(angle)), angle, SIZE);
            strength = smooth(elapsed / 0.08f) * (1 - 0.75f * smooth((k - 0.55f) / 0.45f));
            spout.set(outlet);
        } else {
            stack = drained;
            float elapsed = age - (0.50f + flow);
            if (elapsed < 0.2f) {
                float k = smooth(elapsed / 0.2f);
                place(n, new Vector3f(middle).add(0, k, 0), tilt * (1 - k), SIZE);
            } else if (elapsed < 0.5f) {
                float k = smooth((elapsed - 0.2f) / 0.3f);
                place(n, new Vector3f(middle).add(0, 1, 0).lerp(new Vector3f(vesselFrom).add(0, 3, 0), k), 0, SIZE * (1 - k));
            } else return false;
        }
        return true;
    }

    private Vector3f lipOffset(float angle) {
        return new Vector3f(localLip).mul(SIZE)
                .rotateZ(angle * Mth.DEG_TO_RAD).rotateX(pitch * Mth.DEG_TO_RAD).rotateY(yaw * Mth.DEG_TO_RAD);
    }

    private void place(NodeView node, Vector3f at, float angle, float size) {
        node.moveTo(at.x, at.y, at.z, 0);
        node.rotateTo(pitch, yaw, angle, 0);
        node.scaleTo(size, 0);
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }


    @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        if (!stack.isEmpty()) mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light,
                OverlayTexture.NO_OVERLAY, poses, buffers, mc.level, 0);
    }
}
