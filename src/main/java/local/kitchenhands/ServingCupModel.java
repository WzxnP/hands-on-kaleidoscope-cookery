package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Cookery's single-cup models contain a saucer, the actual vessel and a separate beverage face. */
final class ServingCupModel {
    final BakedModel model;
    private final List<BakedQuad> shell = new ArrayList<>();
    private BakedQuad drink;
    private BakedQuad innerFloor;
    private float centerX = .5f, centerZ = .5f, fullY;
    private final float floorY, lean;

    ServingCupModel(BakedModel model, String tea) {
        this(model,tea,false);
    }

    ServingCupModel(BakedModel model, String tea, boolean measureFloor) {
        this.model = model;
        boolean tilted = tea.equals("biluochun");
        fullY = 3.5f/16;
        // The tall green cup leans 22.5 degrees. Its surface stays horizontal as the level rises.
        lean = tilted ? -0.41421356f : 0;
        for (var quad : ToolContact.faces(model)) {
            int[] data = quad.getVertices();
            int stride = data.length/4;
            float high = -1;
            for (int i=0; i<4; i++) {
                float y = Float.intBitsToFloat(data[i*stride+1]);
                high = Math.max(high,y);
            }
            if (high <= 1.01f/16) continue;
            var center=quad.getDirection().getAxis()==Direction.Axis.Y ? TeaCupLayout.teaFace(quad,tilted) : null;
            if (center!=null) {
                if (quad.getDirection()==Direction.UP) {
                    drink=quad;
                    centerX=(float)center.x;
                    centerZ=(float)center.z;
                    fullY=(float)center.y;
                }
            } else shell.add(quad);
        }
        float fallback = fullY - (tea.equals("sakura_fubuki") ? 1.75f : 1.45f)/16;
        floorY = measureFloor && drink != null ? findInnerFloor(fallback) : fallback;
        if (measureFloor && drink!=null) closeCupBottom(tilted);
    }

    BakedQuad drinkFace() { return drink; }

    // The inverted inner wall has a small floor directly under the beverage quad. Use its
    // highest corner so the horizontal first puddle clears even the slanted green cup's floor.
    private float findInnerFloor(float fallback) {
        float floor = -1;
        for (var quad : shell) {
            if (quad.getDirection().getAxis() != Direction.Axis.Y) continue;
            int[] v = quad.getVertices();
            int stride = v.length/4;
            float high = -1, area = 0, x = 0, z = 0;
            for (int i=0;i<4;i++) {
                int j=i*stride, k=(i+1)%4*stride;
                float vx=Float.intBitsToFloat(v[j]), vz=Float.intBitsToFloat(v[j+2]);
                x+=vx*.25f;
                z+=vz*.25f;
                high=Math.max(high,Float.intBitsToFloat(v[j+1]));
                area+=vx*Float.intBitsToFloat(v[k+2])-vz*Float.intBitsToFloat(v[k]);
            }
            area=Math.abs(area)*128; // square model pixels
            if (area<4.5f || area>11 || Math.abs(x-centerX)>1.5f/16 || Math.abs(z-centerZ)>1.8f/16
                    || high>=fullY-.1f/16) continue;
            if (high>floor) { floor=high; innerFloor=quad; }
        }
        return floor<0 ? fallback : floor+.035f/16;
    }

    // Some finished models leave every interior floor texel transparent. Their native drink
    // normally hides this. Cover the actual inner bottom with an opaque texel of this cup's wall.
    private void closeCupBottom(boolean tilted) {
        var source=innerFloor==null ? drink : innerFloor;
        var sprite=source.getSprite();
        int[] original=source.getVertices(), data=original.clone();
        int stride=data.length/4;
        float u=sprite.getU((tilted ? 15.25f : 12.25f)/16);
        float v=sprite.getV((tilted ? 14.25f : 6.75f)/16);
        for (int i=0;i<4;i++) {
            int to=i*stride, from=(source.getDirection()==Direction.DOWN ? 3-i : i)*stride;
            System.arraycopy(original,from,data,to,stride);
            float delta=innerFloor==null ? floorY-fullY-.015f/16 : .012f/16;
            data[to+1]=Float.floatToRawIntBits(Float.intBitsToFloat(data[to+1])+delta);
            if (innerFloor==null) data[to+2]=Float.floatToRawIntBits(Float.intBitsToFloat(data[to+2])+delta*lean);
            data[to+4]=Float.floatToRawIntBits(u);
            data[to+5]=Float.floatToRawIntBits(v);
        }
        shell.add(new BakedQuad(data,-1,Direction.UP,sprite,true));
    }
    Vec3 surface(Vec3 foot, float scale, float fill) {
        float y = Mth.lerp(fill,floorY,fullY);
        return foot.add(0,(y-1f/16)*scale,(y-fullY)*lean*scale);
    }

    void draw(PoseStack poses, VertexConsumer vertices, int light, Vec3 foot, float size, float fill) {
        poses.pushPose();
        poses.translate(foot.x,foot.y,foot.z);
        poses.scale(size,size,size);
        poses.translate(-centerX,-1f/16,-centerZ);
        for (var quad : shell) vertices.putBulkData(poses.last(),quad,1,1,1,1,light,OverlayTexture.NO_OVERLAY);
        if (drink!=null && fill>0) {
            float offset = Mth.lerp(fill,floorY,fullY)-fullY;
            poses.translate(0,offset,offset*lean);
            vertices.putBulkData(poses.last(),drink,1,1,1,1,light,OverlayTexture.NO_OVERLAY);
        }
        poses.popPose();
    }
}
