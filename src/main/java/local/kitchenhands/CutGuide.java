package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ChoppingBoardBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ChoppingBoardBlockEntity;
import com.pockyl.diegesis.api.client.MeshShape;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.resources.ResourceLocation;
import org.joml.Intersectionf;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Hands-On Delight's dashed cutting mark fitted to Cookery's three-dimensional food at each cut stage. */
final class CutGuide {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("block/white_concrete");
    private static final Vector3f DOWN = new Vector3f(0, -1, 0);
    private Vector3f[] lastModel;
    private int lastCut = -1, lastTotal;
    private record Dash(float from, float to, float y0, float y1) {}
    private record Mark(MeshShape shape, boolean alongZ, float line, List<Dash> dashes) {}
    private record Seam(boolean alongZ, float line, float start, float stop) {}
    record Aim(Vector3f point, Vector3f tangent, boolean onFood, boolean onMark) {}
    private Mark mark, displayed;
    private float fade;

    void frame(StationView view, BoardFood food, boolean knife, float dt) {
        var node = view.node("cut_mark").orElse(null);
        if (node == null) return;
        if (!knife || !(view.level().getBlockEntity(view.pos()) instanceof ChoppingBoardBlockEntity board)
                || board.getCurrentCutStack().isEmpty() || board.getCurrentCutCount() >= board.getMaxCutCount()) {
            node.setVisible(false);
            fade = 0;
            return;
        }
        refresh(food, board);
        if (mark != displayed) {
            node.setShape(mark == null ? null : mark.shape, WHITE, true);
            displayed = mark;
        }
        node.setVisible(mark != null);
        if (mark == null) return;
        node.rotateTo(0, yaw(view, board), 0, 0);
        fade = Math.min(1, fade + dt / 0.18f);
        node.setTint(Math.round(160 * fade) << 24 | 0xffffff);
    }

    private void refresh(BoardFood food, ChoppingBoardBlockEntity board) {
        var model = food.geometry(board);
        int cut = board.getCurrentCutCount(), total = board.getMaxCutCount();
        if (lastModel != model || lastCut != cut || lastTotal != total) {
            lastModel = model;
            lastCut = cut;
            lastTotal = total;
            mark = null;
            if (model != null && model.length != 0) {
                var seam = nativeSeam(board.getModelId(), cut, total);
                float fraction = (cut + 1f) / (total + 1f);
                mark = trace(model, fraction, seam);
                if (mark == null && seam != null) mark = trace(model, fraction, null);
            }
            fade = 0;
        }
    }

    private static float yaw(StationView view, ChoppingBoardBlockEntity board) {
        int boardYaw = board.getBlockState().getValue(ChoppingBoardBlock.FACING).get2DDataValue();
        int sceneYaw = (view.facing().get2DDataValue() + 2) % 4;
        return 90 * ((boardYaw + sceneYaw) % 4);
    }

    Aim aim(StationView view, BoardFood food, ChoppingBoardBlockEntity board, Vector3f cursor) {
        if (cursor == null || board.getCurrentCutStack().isEmpty() || board.getCurrentCutCount() >= board.getMaxCutCount()) return null;
        refresh(food, board);
        if (mark == null) return null;
        float angle = (float)Math.toRadians(yaw(view, board));
        var tangent = (mark.alongZ ? new Vector3f(0,0,1) : new Vector3f(1,0,0)).rotateY(angle);
        var point = food.hitPoint(view, board, cursor);
        if (point == null) return new Aim(cursor, tangent, false, false);
        float along = mark.alongZ ? point.z : point.x;
        float across = mark.alongZ ? point.x : point.z;
        boolean onMark = false;
        // Match BoardBehavior's 1.4-pixel cross-line tolerance. A dash gap is valid only
        // between adjacent dashes on the same surface. Side walls and gaps between pieces miss.
        if (Math.abs(across - mark.line) < 1.4f
                && Math.abs(point.y - top(lastModel, point.x, point.z)) < 0.35f) {
            Dash previous = null;
            for (var dash : mark.dashes) {
                float from = dash.from;
                if (previous != null && dash.from - previous.to < 0.5f && Math.abs(dash.y0 - previous.y1) < 0.85f)
                    from = previous.to;
                if (along >= from - 0.015f && along <= dash.to + 0.015f) {
                    float sx = mark.alongZ ? mark.line : along, sz = mark.alongZ ? along : mark.line;
                    float height = top(lastModel, sx, sz);
                    if (Float.isFinite(height) && Math.abs(height - point.y) < 1f) {
                        point.set(sx, height, sz);
                        onMark = true;
                        break;
                    }
                }
                previous = dash;
            }
        }
        point.sub(8,0,8).rotateY(angle).add(8,2,8);
        return new Aim(point, tangent, true, onMark);
    }

    // Cookery's stage models move the cut piece sideways. These are their parting planes
    // before that displacement. Poultry and rabbit separate their legs on the final cut.
    private static Seam nativeSeam(ResourceLocation id, int cut, int total) {
        if (total != 4 || !id.getNamespace().equals(KitchenHands.COOKERY)) return null;
        return switch (id.getPath()) {
            case "raw_chicken", "cooked_chicken" -> cut == 3 ? new Seam(false, 5.0f, 6, 13)
                    : new Seam(true, 7 + 2*cut, 4.5f, 11.5f);
            case "raw_rabbit", "cooked_rabbit" -> cut == 3 ? new Seam(false, 6, 6, 14)
                    : new Seam(true, 8 + 2*cut, 5.5f, 10.5f);
            case "raw_dough" -> new Seam(true, cut == 3 ? 12 : 7 + 2*cut, 4, 12);
            case "cod", "cooked_cod", "sashimi" -> new Seam(true, 6 + 2*cut, 6, 10);
            case "salmon", "cooked_salmon" -> new Seam(true, 5 + 2*cut, 6.5f, 9.5f);
            case "raw_cow_offal", "cooked_cow_offal", "raw_pork_belly", "cooked_pork_belly",
                    "raw_lamb_chops", "cooked_lamb_chops" -> new Seam(true, 6 + 2*cut, 6, 11);
            default -> null;
        };
    }

    private static Mark trace(Vector3f[] quads, float fraction, Seam seam) {
        float minX = Float.POSITIVE_INFINITY, minZ = minX, maxX = -minX, maxZ = -minX;
        for (var v : quads) {
            minX = Math.min(minX, v.x * 16);
            maxX = Math.max(maxX, v.x * 16);
            minZ = Math.min(minZ, v.z * 16);
            maxZ = Math.max(maxZ, v.z * 16);
        }
        boolean alongZ = seam == null ? maxX - minX >= maxZ - minZ : seam.alongZ;
        float low = alongZ ? minX : minZ, high = alongZ ? maxX : maxZ;
        float start = alongZ ? minZ : minX, stop = alongZ ? maxZ : maxX;
        // A stage can contain several separated pieces. Try the nearest occupied parallel line.
        float target = low + (high - low) * fraction;
        if (seam != null) {
            target = Math.clamp(seam.line, low, high);
            float clippedStart = Math.max(start, seam.start), clippedStop = Math.min(stop, seam.stop);
            if (clippedStop > clippedStart + 0.6f) {
                start = clippedStart;
                stop = clippedStop;
            }
        }
        for (int step = 0; step <= Math.ceil((high-low)*4); step++) {
            float line = target + (step % 2 == 1 ? 1 : -1) * ((step+1)/2) * 0.5f;
            if (line < low || line > high) continue;
            var mesh = MeshShape.builder();
            var dashes = new ArrayList<Dash>();
            for (float at = start; at < stop; at += 1.05f) {
                float end = Math.min(stop, at + 0.6f);
                float[] xs = {line - 0.16f, line - 0.16f, line + 0.16f, line + 0.16f};
                float[] zs = {at, end, end, at};
                // Swapping axes also reverses winding.
                float[] x = alongZ ? xs : zs, z = alongZ ? zs : xs;
                float[] y = new float[4];
                for (int j = 0; j < 4; j++) y[j] = top(quads, x[j], z[j]);
                if (!Float.isFinite(y[0]+y[1]+y[2]+y[3])) continue;
                float highest = Math.max(Math.max(y[0],y[1]),Math.max(y[2],y[3]));
                float lowest = Math.min(Math.min(y[0],y[1]),Math.min(y[2],y[3]));
                if (highest - lowest > 0.85f) continue;
                for (int j = 0; j < 4; j++) {
                    int k = alongZ ? j : 3 - j;
                    mesh.corner(x[k] - 8, y[k] + 0.045f, z[k] - 8, j < 2 ? 0 : 1,
                            j == 0 || j == 3 ? 0 : 1, 0, 1, 0);
                }
                dashes.add(new Dash(at, end, (y[0]+y[3])/2, (y[1]+y[2])/2));
            }
            if (!dashes.isEmpty()) return new Mark(mesh.build(), alongZ, line, dashes);
        }
        return null;
    }

    private static float top(Vector3f[] points, float x, float z) {
        var origin = new Vector3f(x / 16, 4, z / 16);
        float nearest = Float.POSITIVE_INFINITY;
        for (int i = 0; i < points.length; i += 4) {
            for (int triangle = 1; triangle <= 2; triangle++) {
                float t = Intersectionf.intersectRayTriangle(origin, DOWN, points[i], points[i+triangle], points[i+triangle+1], 1e-7f);
                if (t >= 0) nearest = Math.min(nearest, t);
            }
        }
        return (origin.y - nearest) * 16;
    }
}
