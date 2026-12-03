package local.kitchenhands;

import com.pockyl.diegesis.api.client.*;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.impl.client.focus.FocusInput;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ChoppingBoardBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.KitchenShovelItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.Util;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import local.kitchenhands.mixin.WokStateAccess;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;
import net.neoforged.neoforge.client.event.ScreenEvent;

public final class WorkSurface implements StationBehavior {

    // Cookery renders food inside the four-pixel rim. All spatula input must intersect this same plane.
    private static final float PAN_FOOD_Y = 1.8f;
    private static final TagKey<Item> KNIVES = tool("kitchen_knife");
    private static final TagKey<Item> SPATULAS = tool("kitchen_shovel");
    private final KitchenHands.Station station;
    private final ToolMotion motion = new ToolMotion();
    private final BoardFood food = new BoardFood();
    private final CutGuide cutGuide;
    private KnifeCut pendingCut;
    private record KnifeCut(ChoppingBoardBlockEntity board, int stage, ItemStack food, int selected, int slot,
                            ItemStack knife, CutGuide.Aim aim) {
        boolean stillValid(StationView view, LocalPlayer player) {
            return player.getInventory().selected == selected && (slot == selected || player.getMainHandItem().isEmpty())
                    && ItemStack.isSameItemSameComponents(knife, player.getInventory().getItem(slot))
                    && view.level().getBlockEntity(view.pos()) == board && board.getCurrentCutCount() == stage
                    && ItemStack.matches(food,board.getCurrentCutStack());
        }
    }

    private static int knifeSlot(LocalPlayer player) {
        var inventory = player.getInventory();
        if (player.getMainHandItem().is(KNIVES)) return inventory.selected;
        if (!player.getMainHandItem().isEmpty() || player.containerMenu != player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty()) return -1;
        for (int i = 0; i < 36; i++) if (inventory.getItem(i).is(KNIVES)) return i;
        return -1;
    }
    private boolean pressed;
    private boolean heldByClick, moved;
    private long pressedAt;
    private int strokeSlot;
    private Item strokeItem;

    @Override public void onSceneReady(StationView view) {
        view.node("utensil").ifPresent(node -> {
            node.setPainter(motion);
            node.setVisible(false);
        });
    }
    private final Vector3f start = new Vector3f();
    private double lastAngle, sweep;
    private boolean turning;
    private static WorkSurface active;

    WorkSurface(KitchenHands.Station station) {
        this.station = station;
        cutGuide = station == KitchenHands.Station.BOARD ? new CutGuide() : null;
    }

    static boolean usingBlock() { return NativeCookingUse.active(); }

    private static TagKey<Item> tool(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KitchenHands.COOKERY, path));
    }

    @Override public void onOpen(StationView view) {
        motion.reset();
        pendingCut = null;
        pressed = false;
        heldByClick = false;
        turning = false;
        active = this;
        view.showOverlay(new KitchenBar(station, view, stack -> equips(station, stack), point -> {
            var player = Minecraft.getInstance().player;
            if (player == null || !station.contains(view, point)) return false;
            if (BoardAssembly.isActive(view)) {
                return BoardAssembly.dropped(view, point.x, point.z);
            }
            var stack = player.getMainHandItem();
            if (equips(station, stack) && !oilsPot(view, stack)) return true;
            return use(view, point, false);
        }));
    }

    private static boolean equips(KitchenHands.Station station, ItemStack stack) {
        return station == KitchenHands.Station.POT && stack.is(SPATULAS)
                || station == KitchenHands.Station.BOARD && stack.is(KNIVES);
    }

    @Override public void onClose(StationView view) {
        if (active == this) active = null;
        pressed = false;
        heldByClick = false;
        motion.reset();
        pendingCut = null;
        view.showOverlay(null);
        view.node("utensil").ifPresent(n -> n.setVisible(false));
    }

    @Override public boolean onKey(StationView view, int key, int scan, int mods) {
        var mc = Minecraft.getInstance();
        for (int i = 0; i < 9; i++) {
            if (mc.options.keyHotbarSlots[i].matches(key, scan) && mc.player != null) {
                KitchenBar.cancelDrag();
                if (mc.player.getInventory().selected != i) {
                    cancelTool();
                }
                mc.player.getInventory().selected = i;
                return true;
            }
        }
        return false;
    }

    static void releaseForDrawer() {
        if (active != null) active.cancelTool();
    }

    private void cancelTool() {
        WokHandle.cancelDrag();
        if (cutGuide != null) {
            pendingCut = null;
            motion.reset();
        }
        pressed = false;
        if (heldByClick) {
            heldByClick = false;
            FocusInput.get().cancel();
        }
    }

    @Override public void frame(StationView view, float dt) {
        var player = Minecraft.getInstance().player;
        if (!view.isFocused() || player == null) return;
        var node = view.node("utensil").orElse(null);
        if (node == null) return;
        if (BoardAssembly.isActive(view)) {
            cancelTool();
            node.setVisible(false);
            view.node("cut_mark").ifPresent(mark -> mark.setVisible(false));
            return;
        }
        var point = view.cursorOn(station.surfaceHeight(view)).orElse(null);
        var stack = player.getMainHandItem();
        // The drawer renders its own carried sprite and model throughout the drag.
        boolean carrying = KitchenBar.draggingItem() || WokOilPour.holdingShovel(view);
        if (carrying) stack = ItemStack.EMPTY;
        if (cutGuide != null) {
            if (pendingCut != null && !pendingCut.stillValid(view,player)) cancelTool();
            if (motion.takeKnifeContact()) finishCut(view);
            int slot = carrying ? -1 : knifeSlot(player);
            if (slot >= 0) stack = player.getInventory().getItem(slot);
            var aim = slot >= 0 && view.level().getBlockEntity(view.pos()) instanceof ChoppingBoardBlockEntity board
                    ? cutGuide.aim(view, food, board, point) : null;
            cutGuide.frame(view, food, slot >= 0, dt);
            motion.aim(aim);
        }
        if (pressed && (player.getInventory().selected != strokeSlot || !stack.is(strokeItem))) cancelTool();
        var kind = station == KitchenHands.Station.POT && stack.is(SPATULAS) ? ToolMotion.Kind.SPATULA
                : station == KitchenHands.Station.BOARD && stack.is(KNIVES) ? ToolMotion.Kind.KNIFE
                : null;
        if (kind == ToolMotion.Kind.SPATULA) {
            point = WokHandle.usesHandle(view) ? null : view.cursorOn(PAN_FOOD_Y).orElse(null);
        }
        boolean onSurface = station.contains(view, point);
        motion.follow(view, node, stack, kind, point, pressed && point != null, onSurface,
                dt, player.getMainArm());
        if (station == KitchenHands.Station.POT)
            PanStirring.follow(view, point, pressed && kind == ToolMotion.Kind.SPATULA && station.contains(view, point), motion, dt);
    }

    @Override public void onEvent(StationView view, SceneEvent event) {
        if (BoardAssembly.isActive(view)) return;
        if (active != this || !(event instanceof SceneEvent.Stroke stroke) || !stroke.node().equals("surface")) return;
        if (stroke.phase() == SceneEvent.Stroke.Phase.HOVER || stroke.button() > 1) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        boolean cut = station == KitchenHands.Station.BOARD && (player.getMainHandItem().is(KNIVES)
                || stroke.button() == 0 && knifeSlot(player) >= 0);
        boolean stir = station == KitchenHands.Station.POT && player.getMainHandItem().is(SPATULAS);
        var point = view.cursorOn(stir ? PAN_FOOD_Y : station.surfaceHeight(view)).orElse(null);
        var phase = stroke.phase();
        if (cut) {
            if (phase == SceneEvent.Stroke.Phase.START) pressKnife(view, point, stroke.button());
            return;
        }
        if (phase == SceneEvent.Stroke.Phase.START) {
            if (!station.contains(view, point)) return;
            if (station == KitchenHands.Station.POT && stroke.button() == 0 && player.getMainHandItem().isEmpty()) {
                var inside = view.cursorOn(PAN_FOOD_Y).orElse(null);
                if (station.contains(view,inside) && WokHandle.tapFood(view)) return;
            }
            if (stir && oilsPot(view, player.getMainHandItem())) {
                use(view, point, false);
                return;
            }
            pressed = stroke.button() == 0 && stir;
            strokeSlot = player.getInventory().selected;
            strokeItem = player.getMainHandItem().getItem();
            sweep = 0;
            turning = false;
            start.set(point);
            moved = false;
            pressedAt = Util.getMillis();
            if (!pressed) {
                if (stir && view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pan
                        && pan.getStatus()<2 && !pan.isEmpty()) {
                    if (use(view,point,false)) PanStirring.scoop(view,point,player.getMainArm());
                    return;
                }
                if (stir && !(view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pot
                        && pot.getStatus() == 2 && !pot.hasCarrier())) return;
                use(view, point, stroke.button() == 1);
                return;
            }
        }
        if (!pressed) return;
        if (player.getInventory().selected != strokeSlot || !player.getMainHandItem().is(strokeItem)) {
            cancelTool();
            return;
        }
        if (stir && point != null) sampleStir(view, point, phase == SceneEvent.Stroke.Phase.END);
        if (phase == SceneEvent.Stroke.Phase.END) {
            boolean grip = stir && !heldByClick && !moved && Util.getMillis() - pressedAt < 300
                    && station.contains(view, point) && canStir(view);
            pressed = false;
            turning = false;
            heldByClick = grip;
            // Hands-On Delight's PotBehavior keeps a short click attached to the spoon until the next click.
            // A deliberate fast drag remains a completed gesture even if it took less than 300 ms.
            if (grip) view.holdStroke();
        }
    }

    // Diegesis samples its stroke once per render frame. The mouse can trace several
    // distinct points between frames, particularly during a short wrist movement.
    static void dragged(ScreenEvent.MouseDragged.Pre event) {
        WokHandle.dragged(event);
        WorkSurface surface = active;
        if (event.getMouseButton() != 0 || surface == null || !surface.pressed
                || !DiegesisClient.isStationScreen(event.getScreen())) return;
        var player = Minecraft.getInstance().player;
        if (player == null || player.getInventory().selected != surface.strokeSlot
                || !player.getMainHandItem().is(surface.strokeItem)) return;
        var view = DiegesisClient.focusedStation().orElse(null);
        if (view == null || !view.isFocused() || !view.type().id().getNamespace().equals(KitchenHands.ID)
                || !view.type().id().getPath().equals(surface.station.path)) return;
        var screen = event.getScreen();
        var point = view.screenOn((float)(event.getMouseX() / screen.width), (float)(event.getMouseY() / screen.height),
                PAN_FOOD_Y).orElse(null);
        if (point != null) surface.sampleStir(view, point, false);
    }

    public static void pointerMoved(double guiX, double guiY) {
        var surface = active;
        if (surface == null || !surface.heldByClick || !surface.pressed) return;
        var mc = Minecraft.getInstance();
        var view = DiegesisClient.focusedStation().orElse(null);
        if (view == null || mc.screen == null || mc.player == null || mc.player.getInventory().selected != surface.strokeSlot
                || !mc.player.getMainHandItem().is(surface.strokeItem) || !view.isFocused()) return;
        var point = view.screenOn((float)(guiX / mc.screen.width), (float)(guiY / mc.screen.height),
                PAN_FOOD_Y).orElse(null);
        if (point != null) surface.sampleStir(view, point, false);
    }

    // The food can project past the flat board collider. Use this press's actual screen ray.
    static void boardPress(ScreenEvent.MouseButtonPressed.Pre event) {
        var surface = active;
        var mc = Minecraft.getInstance();
        if (surface == null || surface.cutGuide == null || mc.player == null || knifeSlot(mc.player) < 0
                || event.getButton() == 1 && mc.player.getMainHandItem().isEmpty()
                || event.getButton() > 1 || mc.screen != event.getScreen() || !DiegesisClient.isStationScreen(mc.screen)
                || !com.pockyl.diegesis.impl.client.focus.FocusController.get().isInteractive() || FocusInput.get().isBusy()) return;
        var view = DiegesisClient.focusedStation().orElse(null);
        if (view == null || BoardAssembly.isActive(view) || KitchenBar.covers(view, event.getMouseX(), event.getMouseY())
                || StationPicking.overBook(view, event.getMouseX(), event.getMouseY())) return;
        var point = view.screenOn((float)(event.getMouseX() / mc.screen.width),
                (float)(event.getMouseY() / mc.screen.height), 2).orElse(null);
        if (surface.pressKnife(view, point, event.getButton())) event.setCanceled(true);
    }

    private boolean pressKnife(StationView view, Vector3f point, int button) {
        if (point == null || !(view.level().getBlockEntity(view.pos()) instanceof ChoppingBoardBlockEntity board)) return false;
        var aim = cutGuide.aim(view, food, board, point);
        if (!station.contains(view, point) && !(aim != null ? aim.onFood() : food.hitPoint(view, board, point) != null)) return false;
        if (!board.getCurrentCutStack().isEmpty() && board.getCurrentCutCount() >= board.getMaxCutCount()) {
            use(view, point, button == 1);
            return true;
        }
        if (button != 0 || aim == null || !aim.onFood()) return true;
        if (pendingCut != null || !motion.sliced(aim)) return true;
        var player = Minecraft.getInstance().player;
        int slot = knifeSlot(player);
        pendingCut = new KnifeCut(board, board.getCurrentCutCount(), board.getCurrentCutStack().copy(),
                player.getInventory().selected, slot, player.getInventory().getItem(slot).copy(), aim);
        return true;
    }

    private void finishCut(StationView view) {
        // Submit after the contact frame. The native use immediately replaces the rendered cut stage.
        var cut = pendingCut;
        pendingCut = null;
        if (cut == null) return;
        if (cut.aim.onMark()) {
            var player = Minecraft.getInstance().player;
            if (NativeCookingUse.useFromSlot(player, cut.selected == cut.slot ? -1 : cut.slot, cut.knife,
                    () -> use(view, cut.aim.point(), false))) {
                food.cutParticles(view, cut.aim.point(), cut.food);
            }
        } else {
            view.playSound(net.minecraft.sounds.SoundEvents.WOOD_HIT,"surface",.25f,1.6f);
        }
    }

    static boolean canStir(StationView view) {
        if (!(view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pot)) return false;
        return (pot.getStatus() == 0 && !pot.isEmpty()) ||
                (pot.getStatus() == 1 && ((WokStateAccess)pot).kitchenhands$remainingStirs() > 0);
    }

    private boolean oilsPot(StationView view, ItemStack stack) {
        return KitchenShovelItem.hasOil(stack)
                && view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pot
                && !pot.getBlockState().getValue(PotBlock.HAS_OIL);
    }

    private void sampleStir(StationView view, Vector3f point, boolean released) {
        if (start.distanceSquared(point) > 1) moved = true;
        double x = point.x - 8, z = point.z - 8;
        if (!station.contains(view, point) || x*x + z*z < 2.25) {
            sweep = 0;
            turning = false;
            return;
        }
        double angle = Math.atan2(z, x);
        if (turning) {
            double delta = Math.IEEEremainder(angle - lastAngle, 2 * Math.PI);
            // Allow a quarter-turn sampled on a pixel boundary, but reject an
            // ambiguous jump across the diameter. Returning samples add zero.
            if (Math.abs(delta) <= Math.toRadians(100)) sweep += delta;
            else sweep = 0;
            double threshold = released ? Math.toRadians(177) : Math.PI;
            if (Math.abs(sweep) >= threshold) {
                if (canStir(view) && use(view, point, false)) {
                    PanStirring.nudge(view,(float)Math.signum(sweep));
                    PanStirring.scoop(view,point,Minecraft.getInstance().player.getMainArm());
                }
                sweep = Math.copySign(Math.max(0, Math.abs(sweep) - Math.PI), sweep);
            }
        }
        lastAngle = angle;
        turning = true;
    }

    private boolean use(StationView view, Vector3f point, boolean alternate) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || mc.level != view.level()) return false;
        var pos = view.pos();
        if (!view.type().matches(mc.level.getBlockState(pos)) || !mc.player.canInteractWithBlock(pos, 0)) return false;
        Vec3 p = view.toWorld(point.x, station.surfaceHeight(view), point.z);
        Vec3 hit = new Vec3(Mth.clamp(p.x, pos.getX()+0.01, pos.getX()+0.99),
                Mth.clamp(p.y, pos.getY()+0.01, pos.getY()+0.99),
                Mth.clamp(p.z, pos.getZ()+0.01, pos.getZ()+0.99));
        var held = mc.player.getMainHandItem();
        boolean secondary = alternate && switch (station) {
            case STEAM, BOARD, TRAY, TEA -> held.isEmpty();
            case POT -> held.is(SPATULAS)
                    && view.level().getBlockEntity(pos) instanceof PotBlockEntity pot
                    && pot.getStatus() == 2 && !pot.hasCarrier();
            default -> false;
        };
        var nativeHit = new BlockHitResult(hit, Direction.UP, pos, false);
        if (station == KitchenHands.Station.SOUP)
            return StockpotServing.use(view, point, held, alternate, () -> NativeCookingUse.use(mc.gameMode, mc.player, nativeHit, secondary));
        if (station == KitchenHands.Station.TEA)
            return TeaPour.use(view, point, held, alternate, () -> NativeCookingUse.use(mc.gameMode, mc.player, nativeHit, secondary));
        if (station == KitchenHands.Station.POT)
            return WokOilPour.use(view,point,held,() -> PanStirring.drop(view, held,
                    () -> NativeCookingUse.use(mc.gameMode, mc.player, nativeHit, secondary)));
        return NativeCookingUse.use(mc.gameMode, mc.player, nativeHit, secondary);

    }
}
