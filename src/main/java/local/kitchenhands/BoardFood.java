package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ChoppingBoardBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ChoppingBoardBlockEntity;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.client.DiegesisParticles;
import com.pockyl.diegesis.impl.client.focus.Projector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Intersectionf;
import org.joml.Vector3f;

/** Hit-tests the current cut stage in the same model space used by the native board renderer. */
final class BoardFood {
    private ResourceLocation recipeModel;
    private int stage = -1;
    private ModelResourceLocation stageModel;
    private BakedModel baked;
    private Vector3f[] vertices = {};
    private final Vector3f origin = new Vector3f();
    private final Vector3f direction = new Vector3f();
    private TextureAtlasSprite crumbSprite;
    private int crumbColor;

    void cutParticles(StationView view, Vector3f at, ItemStack food) {
        var mc = Minecraft.getInstance();
        var sprite = mc.getItemRenderer().getModel(food,mc.level,mc.player,0).getParticleIcon();
        if (crumbSprite != sprite) {
            crumbSprite = sprite;
            var content = sprite.contents();
            // Hands-On Delight's FoodColors.sample weights opaque pixels by saturation.
            long red = 0, green = 0, blue = 0, total = 0;
            int stride = Math.max(1,Math.max(content.width(),content.height())/32);
            for (int y = 0; y < content.height(); y += stride) {
                for (int x = 0; x < content.width(); x += stride) {
                    int pixel = sprite.getPixelRGBA(0,x,y);
                    if ((pixel >>> 24) < 128) continue;
                    int r = pixel & 255, g = (pixel >> 8) & 255, b = (pixel >> 16) & 255;
                    int weight = 1 + Math.max(r,Math.max(g,b)) - Math.min(r,Math.min(g,b));
                    red += r * weight;
                    green += g * weight;
                    blue += b * weight;
                    total += weight;
                }
            }
            crumbColor = total == 0 ? 0xffb0a170 : 0xff000000 | (int)(red/total)<<16
                    | (int)(green/total)<<8 | (int)(blue/total);
        }
        view.spawnParticles(DiegesisParticles.DUST, at, new Vector3f(0,4,0), 1.2f, 4, crumbColor);
    }

    Vector3f[] geometry(ChoppingBoardBlockEntity board) {
        var id = board.getModelId();
        if (board.getCurrentCutStack().isEmpty() || id == null) return null;
        int cut = Math.min(board.getCurrentCutCount(), board.getMaxCutCount());
        if (!id.equals(recipeModel) || stage != cut) {
            recipeModel = id;
            stage = cut;
            stageModel = ModelResourceLocation.standalone(id.withPath("chopping_board/" + id.getPath() + "/" + stage));
        }
        var models = Minecraft.getInstance().getModelManager();
        var model = models.getModel(stageModel);
        if (baked != model) {
            vertices = faces(model);
            baked = model;
        }
        return vertices;
    }

    Vector3f hitPoint(StationView view, ChoppingBoardBlockEntity board, Vector3f cursor) {
        if (cursor == null) return null;
        var points = geometry(board);
        if (points == null) return null;
        var eye = Projector.camera();
        var aim = view.toWorld(cursor.x, cursor.y, cursor.z);
        float inverse = -board.getBlockState().getValue(ChoppingBoardBlock.FACING).get2DDataValue()
                * (float)(Math.PI / 2);
        modelPoint(origin, eye, view, inverse);
        modelPoint(direction, aim, view, inverse).sub(origin).normalize();
        float nearest = Float.POSITIVE_INFINITY;
        for (int i = 0; i < points.length; i += 4) {
            for (int tri = 1; tri <= 2; tri++) {
                float t = Intersectionf.intersectRayTriangle(origin, direction, points[i], points[i+tri], points[i+tri+1], 1e-7f);
                if (t >= 0 && t < nearest) nearest = t;
            }
        }
        return Float.isFinite(nearest) ? new Vector3f(origin).fma(nearest, direction).mul(16) : null;
    }

    private static Vector3f modelPoint(Vector3f out, Vec3 world, StationView view, float inverse) {
        var pos = view.pos();
        return out.set((float)(world.x - pos.getX() - 0.5), (float)(world.y - pos.getY() - 0.125),
                (float)(world.z - pos.getZ() - 0.5)).rotateY(inverse).add(0.5f, 0, 0.5f);
    }

    private static Vector3f[] faces(BakedModel model) {
        var quads = ToolContact.faces(model);
        var points = new Vector3f[quads.size() * 4];
        int count = 0;
        for (var face : quads) {
            var data = face.getVertices();
            int stride = data.length / 4;
            for (int i = 0; i < data.length; i += stride)
                points[count++] = new Vector3f(Float.intBitsToFloat(data[i]), Float.intBitsToFloat(data[i+1]),
                        Float.intBitsToFloat(data[i+2]));
        }
        return points;
    }
}
