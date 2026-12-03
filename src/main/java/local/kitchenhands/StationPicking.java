package local.kitchenhands;

import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.impl.client.focus.FocusController;
import com.pockyl.diegesis.impl.client.focus.FocusInput;
import com.pockyl.diegesis.impl.client.ClientStation;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import com.pockyl.diegesis.impl.client.focus.Projector;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.MillstoneBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ShawarmaSpitBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ShawarmaSpitBlockEntity;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3d;
import org.joml.Matrix4d;
import org.joml.Matrix4f;

final class StationPicking {
    // Combined outline of all nine mill parts and both spit halves, in model pixels.
    // Independent colliders leave holes and empty corners available for camera orbit.
    private record Part(String id, int fromXZ, int fromY, int toXZ, int toY) {
        NodeDefinition node() {
            return NodeDefinition.builder(id)
                    .collider(new Box(new Vector3f(fromXZ, fromY, fromXZ), new Vector3f(toXZ, toY, toXZ)))
                    .strokes().build();
        }
    }

    private static final Part[] MILL = {
            new Part("mill_foot", -5, 0, 21, 6), new Part("mill_rim", -8, 6, 24, 14),
            new Part("mill_top", -2, 14, 18, 15)
    };
    private static final Part[] SPIT = {
            new Part("spit_base", 0, 0, 16, 7), new Part("spit_rod", 6, 7, 10, 30),
            new Part("spit_cap", 0, 30, 16, 32)
    };

    static boolean handles(KitchenHands.Station station) {
        return station == KitchenHands.Station.MILL || station == KitchenHands.Station.SPIT;
    }

    static void addNodes(SceneDefinition.Builder scene, KitchenHands.Station station) {
        for (Part p : station == KitchenHands.Station.MILL ? MILL : SPIT) scene.node(p.node());
    }

    static void alignSpit(StationView view, BlockState state) {
        if (!state.hasProperty(ShawarmaSpitBlock.HALF)) return;
        int dy = state.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER ? -16 : 0;
        for (var part : SPIT) view.node(part.id()).ifPresent(n -> n.moveTo(0, dy, 0, 0));
    }

    static void stroke(KitchenHands.Station station, StationView view, SceneEvent event) {
        if (!(event instanceof SceneEvent.Stroke stroke) || stroke.phase() != SceneEvent.Stroke.Phase.START
                || (stroke.button() != 0 && stroke.button() != 1)) return;
        if (!stroke.node().startsWith("spit_") && !stroke.node().startsWith("mill_")) return;
        var at = stroke.point();
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 direction = view.toWorld(at.x(), at.y(), at.z()).subtract(eye).normalize();
        use(station, view, eye, direction, false);
    }

    static void press(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0 && event.getButton() != 1) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != event.getScreen() || !DiegesisClient.isStationScreen(mc.screen)
                || !FocusController.get().isInteractive() || FocusInput.get().isBusy()) return;
        var view = DiegesisClient.focusedStation().orElse(null);
        if (view == null || !view.type().id().getNamespace().equals(KitchenHands.ID)
                || !view.type().id().getPath().equals(KitchenHands.Station.SPIT.path)
                || KitchenBar.covers(view, event.getMouseX(), event.getMouseY())
                || overBook(view, event.getMouseX(), event.getMouseY())) return;
        var ray = Projector.rayAt(event.getMouseX(), event.getMouseY());
        if (food(view, ray, false)) event.setCanceled(true);
    }

    static boolean overBook(StationView view, double x, double y) {
        if (!(view instanceof ClientStation station) || station.scene() == null) return false;
        // Use the current event's coordinates. Hover updates once per render frame and can lag a quick drag.
        var ray = Projector.rayAt(x, y);
        var local = station.blockToWorld(new Matrix4d()).invert();
        var origin = local.transformPosition(new Vector3d(ray.origin().x, ray.origin().y, ray.origin().z));
        var dir = local.transformDirection(new Vector3d(ray.direction()));
        var pixels = station.stationToWorld(new Matrix4f()).invert();
        var hit = station.scene().pick(pixels.transformPosition(new Vector3f((float)origin.x, (float)origin.y, (float)origin.z)),
                pixels.transformDirection(new Vector3f((float)dir.x, (float)dir.y, (float)dir.z)),
                node -> node.isEnabled() && node.definition().pickable() && !node.definition().trigger());
        return hit != null && hit.node().id().equals("book_open");
    }

    private static boolean food(StationView view, Projector.Ray ray, boolean placing) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || view.level() != mc.level) return false;
        Vec3 dir = new Vec3(ray.direction().x, ray.direction().y, ray.direction().z);
        var solid = mc.level.clip(new ClipContext(ray.origin(), ray.origin().add(dir.scale(24)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        double limit = solid.getType() == HitResult.Type.MISS ? 24 : solid.getLocation().distanceTo(ray.origin());
        var food = SpitFoodPicking.hit(view, ray, limit);
        if (food == null) return false;
        if (!placing && mc.player.canInteractWithBlock(food.getBlockPos(), 0))
            NativeCookingUse.use(mc.gameMode, mc.player, food, false);
        return true;
    }

    static boolean drop(KitchenHands.Station station, StationView view, double guiX, double guiY) {
        if (!handles(station)) return false;
        // Use the same camera projection as Diegesis. A horizontal plane can have no forward
        // intersection at all for an upward click on the cap of a two-block spit.
        var ray = Projector.rayAt(guiX, guiY);
        if (station == KitchenHands.Station.SPIT && food(view, ray, true)) return false;
        return use(station, view, ray.origin(), new Vec3(ray.direction().x, ray.direction().y, ray.direction().z), true);
    }

    private static boolean use(KitchenHands.Station station, StationView view, Vec3 eye, Vec3 direction, boolean placing) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || mc.level != view.level() || !view.isFocused()) return false;
        var hit = mc.level.clip(new ClipContext(eye, eye.add(direction.scale(24)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos pos = hit.getBlockPos();
        BlockState hitState = mc.level.getBlockState(pos);
        BlockState opened = mc.level.getBlockState(view.pos());
        if (!view.type().matches(opened) || !hitState.is(opened.getBlock()) || !mc.player.canInteractWithBlock(pos, 0)) return false;
        if (station == KitchenHands.Station.MILL) {
            var part = hitState.getValue(MillstoneBlock.PART);
            if (!pos.offset(-part.getPosX(), 0, -part.getPosY()).equals(view.pos())) return false;
        } else {
            BlockPos base = opened.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER ? view.pos().below() : view.pos();
            BlockPos hitBase = hitState.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
            if (!hitBase.equals(base)) return false;
            // Native use on an occupied spit takes its contents even with unrelated food in hand.
            if (placing && mc.level.getBlockEntity(pos) instanceof ShawarmaSpitBlockEntity spit && !spit.cookedItem.isEmpty()) return false;
        }
        return NativeCookingUse.use(mc.gameMode, mc.player, hit, false);
    }

    private StationPicking() {}
}
