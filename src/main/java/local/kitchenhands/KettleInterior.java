package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.client.model.TeapotModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import java.util.EnumSet;

/** Retains the native copper cube's side faces and UVs. Its painted top only opens in the work view. */
final class KettleInterior {
    private static final ModelPart.Cube SHELL=new ModelPart.Cube(0,22,-5.8333f,-3.5833f,-5,10,6,10,0,0,0,true,64,64,
            EnumSet.complementOf(EnumSet.of(Direction.DOWN)));
    static void render(TeapotModel model,PoseStack poses,VertexConsumer out,int light,int overlay) {
        var root=model.root();
        var body=root.getChild("body");
        boolean old=body.skipDraw;
        body.skipDraw=true;
        try { model.renderToBuffer(poses,out,light,overlay); }
        finally { body.skipDraw=old; }
        // visit applies the same root/body animations as the original BER, including its native boiling pose.
        root.visit(poses,(pose,path,index,part)->{
            if (!"/body".equals(path)) return;
            if (index!=0) { part.compile(pose,out,light,overlay,-1); return; }
            SHELL.compile(pose,out,light,overlay,-1);
            float ox=part.minX, oy=part.minY, oz=part.minZ;
            float a=1.88f,b=10-a;
            rim(out,pose,ox,oy,oz,0,0,10,a,light,overlay);
            rim(out,pose,ox,oy,oz,0,b,10,10,light,overlay);
            rim(out,pose,ox,oy,oz,0,a,a,b,light,overlay);
            rim(out,pose,ox,oy,oz,b,a,10,b,light,overlay);
            // Body coordinates are Y-down. The warm, dark wall and floor stay visible above and below the water.
            float floor=4.9f;
            side(out,pose,ox,oy,oz,a,a,b,a,floor,0xff704a3d,light,overlay);
            side(out,pose,ox,oy,oz,b,a,b,b,floor,0xff5f4137,light,overlay);
            side(out,pose,ox,oy,oz,b,b,a,b,floor,0xff825141,light,overlay);
            side(out,pose,ox,oy,oz,a,b,a,a,floor,0xff74483a,light,overlay);
            textured(out,pose,ox+a,oy+floor,oz+a,4,32,0xff68483c,light,overlay);
            textured(out,pose,ox+a,oy+floor,oz+b,4,37,0xff68483c,light,overlay);
            textured(out,pose,ox+b,oy+floor,oz+b,10,37,0xff68483c,light,overlay);
            textured(out,pose,ox+b,oy+floor,oz+a,10,32,0xff68483c,light,overlay);
        });
    }
    private static void rim(VertexConsumer out,PoseStack.Pose p,float x,float y,float z,float x0,float z0,float x1,float z1,int light,int overlay) {
        textured(out,p,x+x0,y,z+z0,10+x0,22+z0,-1,light,overlay);
        textured(out,p,x+x0,y,z+z1,10+x0,22+z1,-1,light,overlay);
        textured(out,p,x+x1,y,z+z1,10+x1,22+z1,-1,light,overlay);
        textured(out,p,x+x1,y,z+z0,10+x1,22+z0,-1,light,overlay);
    }
    private static void side(VertexConsumer out,PoseStack.Pose p,float x,float y,float z,float x0,float z0,float x1,float z1,
                             float deep,int shade,int light,int overlay) {
        textured(out,p,x+x0,y,z+z0,4,32,shade,light,overlay);
        textured(out,p,x+x1,y,z+z1,10,32,shade,light,overlay);
        textured(out,p,x+x1,y+deep,z+z1,10,37,shade,light,overlay);
        textured(out,p,x+x0,y+deep,z+z0,4,37,shade,light,overlay);
    }
    private static void textured(VertexConsumer out,PoseStack.Pose p,float x,float y,float z,float u,float v,int shade,int light,int overlay) {
        out.addVertex(p,x/16,y/16,z/16).setColor(shade).setUv(u/64,v/64).setOverlay(overlay).setLight(light).setNormal(p,0,-1,0);
    }
    private KettleInterior(){}
}
