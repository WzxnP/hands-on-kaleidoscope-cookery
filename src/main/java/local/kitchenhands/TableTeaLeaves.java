package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Small individual leaves use the main blade of Cookery's dried tea leaf sprite. */
final class TableTeaLeaves {
    private static final RenderType LEAF = RenderType.entityCutoutNoCull(
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_cookery", "textures/item/dried_tea_leaves.png"));
    private static final float[] START = {.03f, .30f, .57f};
    private static final float FLIGHT = .18f;

    static float fillAt(float progress) {
        return 1 - (float)Math.pow(1 - Mth.clamp((progress-.08f)/.92f,0,1),1.6);
    }

    private static float angle(TeacupBlock tea, int seat, int leaf) {
        return (BuiltInRegistries.BLOCK.getId(tea) % 7)*.35f + seat*.93f + leaf*2.21f;
    }

    static void stream(PoseStack poses, MultiBufferSource buffers, int light, Vec3 lip, Vec3 surface,
            float progress, TeacupBlock tea, int seat) {
        stream(poses,buffers,light,lip,surface,progress,tea,seat,Vec3.ZERO);
    }
    static void stream(PoseStack poses, MultiBufferSource buffers, int light, Vec3 lip, Vec3 surface,
            float progress, TeacupBlock tea, int seat, Vec3 eye) {
        for (int i=0; i<START.length; i++) {
            float t = (progress-START[i])/FLIGHT;
            if (t<0 || t>=1) continue;
            float a = angle(tea,seat,i);
            var end = surface.add(.018*Mth.cos(a),.0009,.018*Mth.sin(a));
            var point = new Vec3(Mth.lerp(t,lip.x,end.x), Mth.lerp(t*t,lip.y,end.y), Mth.lerp(t,lip.z,end.z));
            // Let the visible leaf run down the front of the stream and come to rest on its surface.
            var towardEye = new Vec3(eye.x-point.x,0,eye.z-point.z).normalize();
            point = point.add(towardEye.scale(.020*Mth.sin(Mth.PI*t)));
            draw(poses,buffers,light,point,a+.8f*(1-t),.92f*(1-t),1);
        }
    }

    static void surface(PoseStack poses, MultiBufferSource buffers, int light, Vec3 surface,
            float fill, int seat, TeacupBlock tea) {
        for (int i=0; i<START.length; i++) {
            float arrives = fillAt(START[i]+FLIGHT);
            if (fill < arrives) continue;
            float settling = Mth.clamp((fill-arrives)/.11f,0,1);
            float a = angle(tea,seat,i);
            double drift = .018 + .009*settling;
            var point = surface.add(drift*Mth.cos(a),.0009,drift*Mth.sin(a));
            draw(poses,buffers,light,point,a+.12f*settling,0,1);
        }
    }

    private static void draw(PoseStack poses, MultiBufferSource buffers, int light, Vec3 center,
            float yaw, float tilt, float size) {
        poses.pushPose();
        poses.translate(center.x,center.y,center.z);
        poses.mulPose(Axis.YP.rotation(yaw));
        poses.mulPose(Axis.XP.rotation(tilt));
        var out = buffers.getBuffer(LEAF);
        var pose = poses.last();
        float x=.022f*size, z=.017f*size;
        vertex(out,pose,-x,-z,2,1,light);
        vertex(out,pose,-x, z,2,10.8f,light);
        vertex(out,pose, x, z,14,10.8f,light);
        vertex(out,pose, x,-z,14,1,light);
        poses.popPose();
    }
    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float z, float u, float v, int light) {
        out.addVertex(pose,x,0,z).setColor(0xffffffff).setUv(u/16,v/16)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
    }
    private TableTeaLeaves() {}
}
