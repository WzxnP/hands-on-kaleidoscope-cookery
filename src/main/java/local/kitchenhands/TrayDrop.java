package local.kitchenhands;

import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationView;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.BambooTrayBlockEntity;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** The tray stores its quarters in world axes. Station axes depend on the side from which it was opened. */
final class TrayDrop {
    private final StationView view;
    private final Cell[] cells = new Cell[4];

    record Cell(float x, float z, float itemX, float itemZ) {}

    TrayDrop(StationView view) {
        this.view = view;
        var random = RandomSource.create(0L);
        for (int slot = 0; slot < cells.length; slot++) {
            random.setSeed(view.pos().asLong() + slot * 31L);
            float worldX = (slot & 1) == 0 ? -4 : 4;
            float worldZ = (slot & 2) == 0 ? -4 : 4;
            float offsetX = (float)((random.nextDouble() - 0.5) * 1.6);
            float offsetZ = (float)((random.nextDouble() - 0.5) * 1.6);
            // A rightward step from a north-facing view is +X, and a step into that view is +Z.
            Direction east = view.facing().getClockWise();
            Direction south = view.facing().getOpposite();
            float x = 8 + worldX * east.getStepX() + worldZ * east.getStepZ();
            float z = 8 + worldX * south.getStepX() + worldZ * south.getStepZ();
            cells[slot] = new Cell(x, z, x + offsetX * east.getStepX() + offsetZ * east.getStepZ(),
                    z + offsetX * south.getStepX() + offsetZ * south.getStepZ());
        }
    }

    int slotAt(Vector3f point) {
        var world = view.toWorld(point.x, point.y, point.z);
        return (world.x - view.pos().getX() >= 0.5 ? 1 : 0) + (world.z - view.pos().getZ() >= 0.5 ? 2 : 0);
    }

    Cell cell(int slot) { return cells[slot]; }

    boolean accepts(int slot, ItemStack held) {
        if (!(view.level().getBlockEntity(view.pos()) instanceof BambooTrayBlockEntity tray) || held.isEmpty()) return false;
        return !held.is(tray.getBlockState().getBlock().asItem()) && tray.canPlaceItemThroughFace(slot, held, Direction.UP);
    }

    void outline(GuiGraphics graphics, int slot, boolean allowed) {
        var c = cells[slot];
        float half = 3.65f;
        Vector2f a = project(c.x - half, c.z - half), b = project(c.x + half, c.z - half);
        Vector2f d = project(c.x - half, c.z + half), e = project(c.x + half, c.z + half);
        if (a == null || b == null || d == null || e == null) return;
        int color = allowed ? 0xffe9f7ab : 0xfff78b7d;
        line(graphics,a,b,color); line(graphics,b,e,color); line(graphics,e,d,color); line(graphics,d,a,color);
        if (!allowed) line(graphics,a,e,color);
    }

    private Vector2f project(float x, float z) {
        return DiegesisClient.toScreen(view.toWorld(x, 2.12f, z)).orElse(null);
    }

    private static void line(GuiGraphics g, Vector2f a, Vector2f b, int color) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(a.x, a.y, 0);
        pose.mulPose(Axis.ZP.rotation((float)Math.atan2(b.y - a.y, b.x - a.x)));
        g.fill(0, 0, Math.round(a.distance(b)), 1, color);
        pose.popPose();
    }
}
