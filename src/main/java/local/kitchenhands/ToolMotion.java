package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class ToolMotion implements NodePainter {
    enum Kind { SPATULA, KNIFE }

    private final Quaternionf rotation = new Quaternionf();
    private final Quaternionf desired = new Quaternionf();
    private ItemStack stack = ItemStack.EMPTY;
    private BakedModel model;
    private ToolContact contact;
    private boolean positioned;
    private CutGuide.Aim hover, impact;
    private float x, z, bottom, size, pivotX, pivotY;
    private float knifeX = 8, knifeZ = 8;
    private final Vector3f edge = new Vector3f();
    private float pivotZ;
    private boolean touched;
    private boolean offeredKnife;
    final Vector3f lipA = new Vector3f(), lipB = new Vector3f();
    private float edgeHeight, bankX, bankZ, aimX, aimZ;
    private final Vector3f panOrigin = new Vector3f();
    private final Vector3f scoopAim = new Vector3f(), shaft = new Vector3f();
    boolean loweredIntoPan() { return positioned && edgeHeight <= 2.55f; }
    private float sliceTime = Float.POSITIVE_INFINITY;

    void aim(CutGuide.Aim aim) { hover = aim; }

    boolean sliced(CutGuide.Aim aim) {
        if (sliceTime < 0.19f) return false;
        impact = aim;
        sliceTime = 0;
        return true;
    }

    boolean takeKnifeContact() {
        boolean ready = touched;
        touched = false;
        return ready;
    }

    void reset() {
        sliceTime = Float.POSITIVE_INFINITY;
        touched = false;
        offeredKnife = false;
        impact = hover = null;
        positioned = false;
        bankX = bankZ = 0;
        stack = ItemStack.EMPTY;
    }

    void follow(StationView view, NodeView node, ItemStack held, Kind kind,
                Vector3f cursor, boolean pressed, boolean inside, float dt, HumanoidArm arm) {
        var turn=kind==Kind.SPATULA ? PanStirring.turning(view,scoopAim) : null;
        if(turn!=null && (cursor==null || !inside)) {
            cursor=new Vector3f(8+scoopAim.x,1.8f,8+scoopAim.z);
            inside=true;
        }
        var target = kind == Kind.KNIFE ? (sliceTime < 0.19f ? impact : hover) : null;
        if (kind == Kind.KNIFE && (target == null || (!target.onFood() && target != impact))) {
            reset();
            node.setVisible(false);
            return;
        }
        if (target != null) {
            inside |= target.point().y > 2.01f;
            cursor = target.point();
        }
        if (kind == null || cursor == null || held.isEmpty() || (!inside && !pressed)) {
            reset();
            node.setVisible(false);
            return;
        }
        var mc = Minecraft.getInstance();
        var currentModel = mc.getItemRenderer().getModel(held, mc.level, mc.player, 0);
        if (model != currentModel) {
            contact = new ToolContact(currentModel);
            model = currentModel;
        }
        boolean spatula = kind == Kind.SPATULA;
        boolean knife = kind == Kind.KNIFE;
        offeredKnife = knife && sliceTime >= 0.19f && mc.player.getMainHandItem().isEmpty();
        boolean right = arm == HumanoidArm.RIGHT;
        float dx = cursor.x - 8, dz = cursor.z - 8;
        pivotZ = 0;
        if (spatula) {
            float radius = (float)Math.hypot(dx, dz);
            if (radius > 3.85f) {
                dx *= 3.85f / radius;
                dz *= 3.85f / radius;
            }
        }
        float targetBottom;
        float turnAge=turn==null ? 0 : turn.age();
        float knifeDown = 0;
        if (spatula) {
            size = 0.72f;
            contact.spatulaPivot(edge);
            pivotX = edge.x;
            pivotY = edge.y;
            boolean start = !positioned || !held.is(stack.getItem());
            float grip=turn==null ? 0 : SpatulaTurn.grip(turnAge);
            if(turn!=null) {
                HeldToolPose.SPATULA.spatula(view,right,scoopAim.x,scoopAim.z,0,0,true,desired);
                desired.transform(shaft.set(-1,-1,0));
                shaft.y=0;
                shaft.normalize();
                // The working face sits behind its leading lip; slide that face under the food.
                dx=Mth.lerp(grip,dx,scoopAim.x-1.05f*shaft.x);
                dz=Mth.lerp(grip,dz,scoopAim.z-1.05f*shaft.z);
            }
            float blend = (float)-Math.expm1(-18f * Math.max(0, dt));
            blend=Mth.lerp(grip,blend,1);
            float nextX = start ? dx : Mth.lerp(blend, aimX, dx);
            float nextZ = start ? dz : Mth.lerp(blend, aimZ, dz);
            // Bank the broad metal face into a moving sweep. Released or stationary, it settles flat.
            float speed = pressed && !start && dt > 0 ? .018f / dt : 0;
            float lean = (float)-Math.expm1(-12f * Math.max(0, dt));
            bankX = Mth.lerp(lean, bankX, Mth.clamp((nextX - aimX) * speed, -.32f, .32f));
            bankZ = Mth.lerp(lean, bankZ, Mth.clamp((nextZ - aimZ) * speed, -.32f, .32f));
            aimX = nextX;
            aimZ = nextZ;
            HeldToolPose.SPATULA.spatula(view,right,aimX,aimZ,bankX*(1-grip),bankZ*(1-grip),pressed || grip>.5f,desired);
            if(turn!=null) desired.rotateAxis(SpatulaTurn.wrist(turnAge)*turn.sign,-.7071068f,-.7071068f,0);
            targetBottom=Mth.lerp(grip,pressed ? 1.35f : 4.8f,1.35f)+SpatulaTurn.bladeLift(turnAge);
        } else {
            size = 0.45f;
            // Keep the impact visible even when a frame spans the 50 ms downstroke.
            if (sliceTime < 0.19f) {
                float previous = sliceTime;
                sliceTime += Math.max(0, dt);
                boolean contactFrame = previous < 0.05f && sliceTime >= 0.05f;
                if (contactFrame) touched = true;
                float pulse = contactFrame ? 1 :
                        sliceTime < 0.05f ? sliceTime / 0.05f : (0.19f - sliceTime) / 0.14f;
                knifeDown = Mth.clamp(pulse, 0, 1);
            }
            // At impact the 1.8 iron knife's sharpened edge is 0.58 model pixels
            // below the top face (fixed-display sprite, 0.45 scale, 20° tilt).
            targetBottom = Math.max(2.04f, cursor.y - 0.58f) + 2.4f;
            HeldToolPose.CLEAVER.alongMark(right, target.tangent(), desired);
        }

        boolean snap = !positioned || !held.is(stack.getItem()) || (knife && target != null && target == impact);
        float follow = snap ? 1 : (float)-Math.expm1(-Math.max(0, dt) * (knife ? 22 : pressed ? 24 : 18));
        if(turn!=null) follow=Mth.lerp(SpatulaTurn.grip(turnAge),follow,1);
        if (knife && !positioned) bottom = targetBottom + 4;
        float heightFollow = knife ? (float)-Math.expm1(-22f * Math.max(0, dt)) : follow;
        if (knife) {
            float lateral = target == impact ? 1 : heightFollow;
            x = knifeX += (8 + dx - knifeX) * lateral;
            z = knifeZ += (8 + dz - knifeZ) * lateral;
        }
        bottom += (targetBottom - bottom) * heightFollow;
        if (knife || snap) rotation.set(desired);
        else rotation.slerp(desired, follow).normalize();
        // Only filter the hover height. Filtering the impact as well masks the 50 ms contact.
        float originY;
        if (knife) {
            contact.cuttingEdge(rotation,edge);
            pivotX = edge.x;
            pivotY = edge.y;
            pivotZ = edge.z;
            originY = Mth.lerp(knifeDown, bottom, targetBottom - 2.4f);
        } else {
            contact.fitSpatula(rotation,size,pivotX,pivotY,aimX,aimZ,bottom,panOrigin);
            x=panOrigin.x;
            z=panOrigin.z;
            originY=panOrigin.y;
            contact.spatulaLip(rotation, size, pivotX, pivotY, panOrigin, lipA, lipB);
            edgeHeight = Math.min(lipA.y, lipB.y);
        }
        stack = held;
        positioned = true;
        node.setVisible(true);
        node.moveTo(x, originY, z, 0);
    }

    @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
        if (stack.isEmpty() || model == null) return;
        poses.pushPose();
        poses.mulPose(rotation);
        poses.scale(size, size, size);
        poses.translate(-pivotX, -pivotY, -pivotZ);
        poses.scale(16, 16, 16);
        var drawn = offeredKnife ? DiegesisClient.tinted(buffers, 0x8cffffff) : DiegesisClient.items(buffers);
        Minecraft.getInstance().getItemRenderer().render(stack, ItemDisplayContext.NONE, false,
                poses, drawn, light, OverlayTexture.NO_OVERLAY, model);
        poses.popPose();
    }
}
