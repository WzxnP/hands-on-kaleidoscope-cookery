package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.EmptyCupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One native tray and independent instances of the actual finished cup with its drink face detached. */
final class TableCupModel {
    // Centres and rotations from Cookery's laid-out empty cups. The seats are also used by hit testing.
    private static final float[][] SEATS = {
            {8,8,22.5f}, {10.5f,10.5f,0, 5.75f,5.75f,45},
            {11,11,0, 5,9.5f,22.5f, 9.5f,5,0},
            {11,11,0, 5,11,0, 11,5,0, 5,5,0}
    };
    // Native flower and cherry blossom cups have a handle. Orient the handles toward free space.
    private static final float[][] HANDLE_YAW = {{0}, {180,0}, {180,90,-90}, {-135,45,-135,45}};
    private static final Map<TeacupBlock,TableCupModel[]> CACHE = new IdentityHashMap<>();
    private final TeacupBlock tea;
    private final BakedModel traySource;
    private final ServingCupModel cup;
    private final List<BakedQuad> tray = new ArrayList<>();
    private final Vec3[] anchors;
    private final float[] angles;
    private final Vec3[] mouth = new Vec3[4];

    static TableCupModel of(BlockState state, TeacupBlock tea) {
        int count = state.getBlock() instanceof TeacupBlock placed
                ? state.getValue(placed.getCupCountProperty()) : state.getValue(EmptyCupBlock.CUP_COUNT);
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var single = tea.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING,Direction.NORTH)
                .setValue(tea.getCupCountProperty(),1).setValue(tea.getTeaCountProperty(),1);
        var plain = ModBlocks.EMPTY_CUP.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING,facing)
                .setValue(EmptyCupBlock.CUP_COUNT,1);
        var mesh = renderer.getBlockModel(single);
        var tray = renderer.getBlockModel(plain);
        var entries = CACHE.computeIfAbsent(tea,k -> new TableCupModel[16]);
        int index = (count-1)*4 + facing.get2DDataValue();
        var instance = entries[index];
        // Sprite UVs belong to the current atlas. A resource reload supplies fresh baked objects.
        if (instance == null || instance.cup.model != mesh || instance.traySource != tray)
            entries[index] = instance = new TableCupModel(tea,mesh,tray,count,facing);
        return instance;
    }

    private TableCupModel(TeacupBlock tea, BakedModel mesh, BakedModel traySource, int count, Direction facing) {
        this.tea = tea;
        this.traySource = traySource;
        String variety = BuiltInRegistries.BLOCK.getKey(tea).getPath();
        cup = new ServingCupModel(mesh,variety,true);
        for (var quad : ToolContact.faces(traySource)) {
            int[] v = quad.getVertices();
            int stride = v.length/4;
            boolean base = true;
            for (int i=0;i<4;i++) if (Float.intBitsToFloat(v[i*stride+1])>1.01f/16) base=false;
            // The vessel can have a flat underside at y=1. Only the tray spans the block.
            float width = Math.max(Math.abs(Float.intBitsToFloat(v[0])-Float.intBitsToFloat(v[2*stride])),
                    Math.abs(Float.intBitsToFloat(v[2])-Float.intBitsToFloat(v[2*stride+2])));
            if (base && width>.6f) tray.add(quad);
        }
        readMouth();
        anchors = new Vec3[count];
        angles = new float[count];
        float[] seats = SEATS[count-1];
        float facingYaw = switch (facing) {
            case EAST -> -90; case SOUTH -> 180; case WEST -> 90; default -> 0;
        };
        for (int i=0;i<count;i++) {
            double x=(seats[i*3]-8)/16, z=(seats[i*3+1]-8)/16;
            anchors[i]=new Vec3(x,1f/16,z).yRot(facingYaw*Mth.DEG_TO_RAD).add(.5,0,.5);
            float yaw=seats[i*3+2]-22.5f;
            if (variety.equals("sakura_fubuki") || variety.equals("flower_tea")) yaw=HANDLE_YAW[count-1][i];
            // The tall cups lean inward at the rim, leaving their broad feet on the outside of the tray.
            if (variety.equals("biluochun")) yaw=count==1 ? 0 : x>0 ? 90 : -90;
            angles[i]=(facingYaw+yaw)*Mth.DEG_TO_RAD;
        }
    }

    private void readMouth() {
        if (cup.drinkFace()==null) {
            double r=1.5/16;
            mouth[0]=new Vec3(-r,0,-r); mouth[1]=new Vec3(-r,0,r);
            mouth[2]=new Vec3(r,0,r); mouth[3]=new Vec3(r,0,-r);
            return;
        }
        int[] data=cup.drinkFace().getVertices();
        int stride=data.length/4;
        Vec3 center=Vec3.ZERO;
        for (int i=0;i<4;i++) {
            int j=i*stride;
            mouth[i]=new Vec3(Float.intBitsToFloat(data[j]),0,Float.intBitsToFloat(data[j+2]));
            center=center.add(mouth[i]);
        }
        center=center.scale(.25);
        for (int i=0;i<4;i++) mouth[i]=mouth[i].subtract(center);
    }

    int count() { return anchors.length; }

    Vec3 surface(int seat, float fill) {
        return cup.surface(Vec3.ZERO,1,Mth.clamp(fill,0,1)).yRot(angles[seat]).add(anchors[seat]);
    }

    int closest(Vec3 hit) {
        int closest=0;
        double best=Double.POSITIVE_INFINITY;
        for (int i=0;i<anchors.length;i++) {
            double dx=hit.x-anchors[i].x, dz=hit.z-anchors[i].z;
            double distance=dx*dx+dz*dz;
            if (distance<best) { best=distance; closest=i; }
        }
        return closest;
    }

    boolean mouthContains(int seat, Vec3 hit, double margin) {
        var p=hit.subtract(anchors[seat]).yRot(-angles[seat]);
        for (int i=0;i<4;i++) {
            var a=mouth[i];
            var b=mouth[(i+1)%4];
            double dx=b.x-a.x, dz=b.z-a.z;
            double cross=dx*(p.z-a.z)-dz*(p.x-a.x);
            double inside=dz*a.x-dx*a.z;
            if (Math.copySign(1,inside)*cross < -margin*Math.hypot(dx,dz)) return false;
        }
        return true;
    }

    void draw(PoseStack poses, MultiBufferSource buffers, int light, float[] levels) {
        var vertices=buffers.getBuffer(Sheets.cutoutBlockSheet());
        for (var quad : tray) vertices.putBulkData(poses.last(),quad,1,1,1,1,light,OverlayTexture.NO_OVERLAY);
        for (int i=0;i<count();i++) {
            var foot=anchors[i];
            float fill=Mth.clamp(levels[i],0,1);
            poses.pushPose();
            poses.translate(foot.x,foot.y,foot.z);
            poses.mulPose(Axis.YP.rotation(angles[i]));
            cup.draw(poses,vertices,light,Vec3.ZERO,1,fill);
            poses.popPose();
        }
        for (int i=0;i<count();i++) {
            float fill=Mth.clamp(levels[i],0,1);
            if (fill>0) TableTeaLeaves.surface(poses,buffers,light,surface(i,fill),fill,i,tea);
        }
    }
}
