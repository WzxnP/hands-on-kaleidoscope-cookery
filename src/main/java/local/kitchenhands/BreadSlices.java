package local.kitchenhands;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.DiegesisClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** The same lengthwise cut through the bread sprite as Hands-On Delight ItemVoxels.Icon.half. */
final class BreadSlices {
    final TextureAtlasSprite sprite;
    private final int width, height;
    private final int[][] first, end;

    BreadSlices(TextureAtlasSprite sprite) {
        this.sprite = sprite;
        var contents = sprite.contents();
        width = Math.min(32, contents.width());
        height = Math.min(32, contents.height());
        first = new int[2][height];
        end = new int[2][height];
        boolean[][] solid = new boolean[height][width];
        double mx=0, my=0, xx=0, xy=0, yy=0;
        int count=0;
        for (int y=0; y<height; y++) for (int x=0; x<width; x++) {
            if (contents.isTransparent(0, x*contents.width()/width, y*contents.height()/height)) continue;
            solid[y][x]=true;
            count++; mx+=x; my+=y; xx+=x*x; xy+=x*y; yy+=y*y;
        }
        if (count==0) return;
        mx/=count; my/=count;
        double line=0.5*Math.atan2(2*(xy/count-mx*my), xx/count-mx*mx-yy/count+my*my);
        for (int y=0; y<height; y++) {
            first[0][y]=first[1][y]=width;
            for (int x=0; x<width; x++) {
                if (!solid[y][x]) continue;
                int half=(-(x-mx)*Math.sin(line)+(y-my)*Math.cos(line))>=0 ? 1 : 0;
                first[half][y]=Math.min(first[half][y],x);
                end[half][y]=Math.max(end[half][y],x+1);
            }
        }
    }

    void draw(PoseStack poses, MultiBufferSource buffers, int light, boolean top, float size) {
        int half=top ? 1 : 0;
        var out=DiegesisClient.items(buffers).getBuffer(Sheets.cutoutBlockSheet());
        var pose=poses.last();
        for (int y=0; y<height; y++) {
            int a=first[half][y], b=end[half][y];
            if (a>=b) continue;
            float u0=(float)a/width, u1=(float)b/width, v0=(float)y/height, v1=(float)(y+1)/height;
            float x0=(u0-.5f)*size,x1=(u1-.5f)*size,z0=(v0-.5f)*size,z1=(v1-.5f)*size;
            out.addVertex(pose,x0,0,z1).setColor(-1).setUv(sprite.getU(u0),sprite.getV(v1)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
            out.addVertex(pose,x1,0,z1).setColor(-1).setUv(sprite.getU(u1),sprite.getV(v1)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
            out.addVertex(pose,x1,0,z0).setColor(-1).setUv(sprite.getU(u1),sprite.getV(v0)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
            out.addVertex(pose,x0,0,z0).setColor(-1).setUv(sprite.getU(u0),sprite.getV(v0)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,0,1,0);
        }
    }
}
