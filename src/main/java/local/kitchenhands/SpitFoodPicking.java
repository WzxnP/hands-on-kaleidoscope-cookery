package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ShawarmaSpitBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ShawarmaSpitBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.impl.client.focus.Projector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.WeakHashMap;

/** World-space input for the pieces actually drawn by the Cookery renderer. */
public final class SpitFoodPicking {
    private static final WeakHashMap<ShawarmaSpitBlockEntity, Frame> FRAMES = new WeakHashMap<>();

    public static final class Frame {
        private final Matrix4f blockInverse = new Matrix4f();
        private final Matrix4f[] pieces = new Matrix4f[8];
        private int count;

        public void add(PoseStack poses) {
            if (count >= pieces.length) return;
            if (pieces[count] == null) pieces[count] = new Matrix4f();
            blockInverse.mul(poses.last().pose(), pieces[count++]);
        }
    }

    public static Frame begin(ShawarmaSpitBlockEntity spit, PoseStack poses) {
        var view = DiegesisClient.focusedStation().orElse(null);
        if (view == null || view.level() != spit.getLevel() || !view.type().id().getNamespace().equals(KitchenHands.ID)
                || !view.type().id().getPath().equals(KitchenHands.Station.SPIT.path)) return null;
        BlockPos pos = spit.getBlockPos(), base = base(view);
        if (!pos.equals(base) && !pos.equals(base.above())) return null;
        var frame = FRAMES.computeIfAbsent(spit, ignored -> new Frame());
        frame.count = 0;
        frame.blockInverse.set(poses.last().pose()).invert();
        return frame;
    }

    private static BlockPos base(StationView view) {
        var state = view.level().getBlockState(view.pos());
        return state.hasProperty(ShawarmaSpitBlock.HALF) && state.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER
                ? view.pos().below() : view.pos();
    }

    static BlockHitResult hit(StationView view, Projector.Ray ray, double limit) {
        var direction = new Vec3(ray.direction().x, ray.direction().y, ray.direction().z);
        BlockHitResult selected = null;
        var base = base(view);
        for (int half = 0; half < 2; half++) {
            var pos = base.above(half);
            if (!(view.level().getBlockEntity(pos) instanceof ShawarmaSpitBlockEntity spit) || spit.cookedItem.isEmpty()) continue;
            var frame = FRAMES.get(spit);
            if (frame == null || frame.count == 0) continue;
            ItemStack stack = spit.cookingItem.isEmpty() ? spit.cookedItem : spit.cookingItem;
            var model = Minecraft.getInstance().getItemRenderer().getModel(stack, view.level(), null, 0);
            PoseStack display = new PoseStack();
            model = model.applyTransform(ItemDisplayContext.FIXED, display, false);
            if (model.isCustomRenderer()) continue;
            display.translate(-0.5, -0.5, -0.5);
            for (int copy = 0; copy < frame.count; copy++) {
                Matrix4f toModel = frame.pieces[copy].mul(display.last().pose(), new Matrix4f()).invert();
                Vec3 origin = transformed(toModel.transformPosition(ray.origin().subtract(Vec3.atLowerCornerOf(pos)).toVector3f()));
                Vec3 dir = transformed(toModel.transformDirection(new Vector3f(ray.direction())));
                var random = RandomSource.create(42);
                double nearest = limit;
                for (var pass : model.getRenderPasses(stack, false)) {
                    for (int side = 0; side <= 6; side++) {
                        random.setSeed(42L);
                        for (var quad : pass.getQuads(null, side == 6 ? null : Direction.from3DDataValue(side), random))
                            nearest = Math.min(nearest, intersection(quad, origin, dir, nearest));
                    }
                }
                if (nearest < limit) {
                    limit = nearest;
                    selected = new BlockHitResult(ray.origin().add(direction.scale(nearest)), Direction.UP, pos, false);
                }
            }
        }
        return selected;
    }

    private static Vec3 transformed(Vector3f v) { return new Vec3(v.x, v.y, v.z); }

    private static double intersection(BakedQuad quad, Vec3 origin, Vec3 direction, double limit) {
        int[] data = quad.getVertices();
        int stride = data.length / 4;
        Vec3 a = vertex(data, 0), relative = origin.subtract(a);
        for (int tri = 1; tri <= 2; tri++) {
            int b = tri * stride, c = b + stride;
            Vec3 ab = vertex(data, b).subtract(a), ac = vertex(data, c).subtract(a);
            Vec3 p = direction.cross(ac);
            double det = ab.dot(p);
            if (Math.abs(det) < 1.0e-9) continue;
            double u = relative.dot(p) / det;
            if (u < 0 || u > 1) continue;
            Vec3 q = relative.cross(ab);
            double v = direction.dot(q) / det;
            if (v < 0 || u + v > 1) continue;
            double t = ac.dot(q) / det;
            if (t <= 0 || t >= limit) continue;
            var sprite = quad.getSprite();
            var texture = sprite.contents();
            int x = Mth.clamp((int)(sprite.getUOffset(uv(data, 4, b, c, u, v)) * texture.width()), 0, texture.width() - 1);
            int y = Mth.clamp((int)(sprite.getVOffset(uv(data, 5, b, c, u, v)) * texture.height()), 0, texture.height() - 1);
            if (!texture.isTransparent(0, x, y)) return t;
        }
        return limit;
    }

    private static float uv(int[] data, int field, int b, int c, double u, double v) {
        return (float)((1 - u - v) * Float.intBitsToFloat(data[field])
                + u * Float.intBitsToFloat(data[b + field]) + v * Float.intBitsToFloat(data[c + field]));
    }

    private static Vec3 vertex(int[] data, int offset) {
        return new Vec3(Float.intBitsToFloat(data[offset]), Float.intBitsToFloat(data[offset + 1]), Float.intBitsToFloat(data[offset + 2]));
    }
}
