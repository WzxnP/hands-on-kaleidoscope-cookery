package local.kitchenhands;

import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.ScreenOverlay;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.InventoryDrawer;
import com.pockyl.diegesis.impl.client.focus.FocusController;
import com.pockyl.diegesis.impl.client.focus.FocusInput;
import com.pockyl.diegesis.impl.client.focus.FocusScreen;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import local.kitchenhands.mixin.DrawerAccess;
import local.kitchenhands.mixin.DrawerSounds;
import com.pockyl.diegesis.impl.client.focus.UiSounds;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Vector2f;
import org.joml.Vector3f;

public final class KitchenBar implements ScreenOverlay {
    private static KitchenBar active;
    private final KitchenHands.Station station;
    private final StationView view;
    private final Predicate<ItemStack> tool;
    private final Predicate<Vector3f> drop;
    private final TrayDrop tray;
    private int source = -1, selected;
    private ItemStack unit = ItemStack.EMPTY;
    private boolean latched, swallowRelease, releasedAtEdge;
    private long returning;
    private float returnX, returnY;
    record DropPreview(Vector3f origin, Vector3f lean, float size) {}
    private DropPreview dropPreview;

    KitchenBar(KitchenHands.Station station, StationView view, Predicate<ItemStack> tool, Predicate<Vector3f> drop) {
        this.station = station;
        this.view = view;
        this.tool = tool;
        this.drop = drop;
        tray = station == KitchenHands.Station.TRAY ? new TrayDrop(view) : null;
        active = this;
    }

    static InventoryDrawer drawer() {
        var d = InventoryDrawer.DEFAULT;
        return new InventoryDrawer(InventoryDrawer.Side.BOTTOM, d.align(), d.icon(), d.iconTexture(),
                d.hoverZone(), d.openDelay(), d.closeDelay(), d.slideTime(), d.margin(),
                InventoryDrawer.Style.MINIMAL, 0, 0x8c1e140c, true, true);
    }

    private boolean valid(LocalPlayer p) {
        return source >= 0 && p != null && view.isFocused() && p.containerMenu == p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty() && selected == p.getInventory().selected
                && ItemStack.isSameItemSameComponents(unit, p.getInventory().getItem(source));
    }

    public static ItemStack carried() {
        var bar = active;
        return bar != null && bar.returning == 0 && bar.valid(Minecraft.getInstance().player) ? bar.unit : ItemStack.EMPTY;
    }

    public static ItemStack displayStack(int slot, ItemStack stack) {
        var bar = active;
        return bar != null && slot == bar.source && bar.valid(Minecraft.getInstance().player)
                ? stack.copyWithCount(stack.getCount() - 1) : stack;
    }

    static boolean draggingItem() { return !carried().isEmpty(); }
    public static boolean blocksEdgeNavigation(double x,double y) {
        var bar = active;
        if (bar == null || !bar.view.isFocused()) return false;
        if (bar.releasedAtEdge && !bar.atEdge(x,y)) bar.releasedAtEdge = false;
        return bar.source >= 0 || bar.releasedAtEdge || covers(bar.view,x,y);
    }

    private boolean atEdge(double x,double y) {
        var screen = Minecraft.getInstance().screen;
        if (screen == null || !(view instanceof com.pockyl.diegesis.impl.client.ClientStation s)) return false;
        float zone = s.scene().definition().camera().neighbors().zone();
        return x <= screen.width*zone || x >= screen.width*(1-zone)
                || y <= screen.height*zone || y >= screen.height*(1-zone);
    }
    static DropPreview dropPreview(StationView view) {
        return active != null && active.view == view ? active.dropPreview : null;
    }

    public static boolean aimTray(Vector3f target,double x,double y) {
        var bar = active;
        var mc = Minecraft.getInstance();
        if (bar == null || bar.tray == null || bar.source < 0 || bar.returning != 0 || mc.screen == null
                || !bar.valid(mc.player) || covers(bar.view,x,y)) return false;
        var p = bar.view.screenOn((float)(x/mc.screen.width),(float)(y/mc.screen.height),2).orElse(null);
        if (!bar.station.contains(bar.view,p)) return false;
        int slot = bar.tray.slotAt(p);
        if (!bar.tray.accepts(slot,bar.unit)) return false;
        var cell = bar.tray.cell(slot);
        target.set(cell.itemX(),3.4f,cell.itemZ());
        return true;
    }
    static boolean covers(StationView view, double x, double y) {
        return active == null || active.view != view || active.onMode(x,y) || DrawerAccess.kitchenhands$slotAt(x,y) != -1;
    }

    static void cancelDrag() {
        if (active != null) active.clear();
    }

    private void clear() {
        source = -1;
        unit = ItemStack.EMPTY;
        returning = 0;
        latched = false;
        swallowRelease = false;
    }

    @Override public void onClosed() {
        if (active == this) active = null;
        clear();
    }

    static void pressed(ScreenEvent.MouseButtonPressed.Pre event) {
        var bar = active;
        var mc = Minecraft.getInstance();
        if (bar == null || mc.player == null || mc.screen != event.getScreen() || !bar.view.isFocused()
                || !DiegesisClient.isStationScreen(mc.screen) || !FocusController.get().isInteractive()
                || !mc.player.containerMenu.getCarried().isEmpty() || mc.player.containerMenu != mc.player.inventoryMenu) return;
        double x = event.getMouseX(), y = event.getMouseY();
        int slot = DrawerAccess.kitchenhands$slotAt(x,y);
        if (bar.onMode(x,y)) return;
        if (slot == -1 && (bar.source < 0 || bar.returning != 0)) return;
        if (slot == -1 && StationPicking.overBook(bar.view,x,y)) {
            bar.clear();
            return;
        }
        if (event.getButton() != 0) {
            if (bar.source >= 0 && bar.returning == 0) {
                bar.flyBack(x,y);
                event.setCanceled(true);
            } else if (slot != -1) event.setCanceled(true);
            return;
        }
        if (bar.latched && slot >= 0 && slot != bar.source && bar.moveOneTo(mc.player,slot)) {
            bar.clear();
            bar.swallowRelease = true;
        } else if (slot >= 0 && !mc.player.getInventory().getItem(slot).isEmpty()) {
            if (bar.latched && slot == bar.source) {
                bar.clear();
            } else {
                bar.clear();
                WorkSurface.releaseForDrawer();
                if (FocusInput.get().isBusy()) { event.setCanceled(true); return; }
                bar.source = slot;
                bar.selected = mc.player.getInventory().selected;
                bar.unit = mc.player.getInventory().getItem(slot).copyWithCount(1);
                DrawerSounds.kitchenhands$pickUp(bar.view.pos().getCenter());
            }
        } else if (slot == -1 && bar.latched) {
            bar.commit(x,y);
            bar.swallowRelease = true;
        } else if (slot != -1) {
            bar.clear();
        }
        event.setCanceled(true);
    }

    static void released(ScreenEvent.MouseButtonReleased.Pre event) {
        var bar = active;
        var mc = Minecraft.getInstance();
        if (bar == null || event.getButton() != 0 || mc.screen != event.getScreen() || !DiegesisClient.isStationScreen(mc.screen)) return;
        if (bar.swallowRelease) {
            bar.swallowRelease = false;
            event.setCanceled(true);
            return;
        }
        if (bar.source < 0 || bar.returning != 0 || bar.latched) return;
        event.setCanceled(true);
        if (!bar.valid(mc.player)) { bar.clear(); return; }
        double x = event.getMouseX(), y = event.getMouseY();
        if (DrawerAccess.kitchenhands$slotAt(x,y) == bar.source) {
            if (bar.tool.test(bar.unit) && !BoardAssembly.isActive(bar.view)) {
                bar.equip(mc.player);
                bar.clear();
            } else bar.latched = true;
        } else {
            int to = DrawerAccess.kitchenhands$slotAt(x,y);
            if (to >= 0 && bar.moveOneTo(mc.player,to)) bar.clear();
            else bar.commit(x,y);
        }
    }

    private boolean moveOneTo(LocalPlayer player,int to) {
        if (!valid(player) || to == source) return false;
        var menu = player.inventoryMenu;
        int from = source < 9 ? source+36 : source;
        int target = to < 9 ? to+36 : to;
        var there = menu.getSlot(target).getItem();
        if (!there.isEmpty() && (!ItemStack.isSameItemSameComponents(there,unit)
                || there.getCount() >= menu.getSlot(target).getMaxStackSize(unit))) return false;
        var mode = Minecraft.getInstance().gameMode;
        if (mode == null) return false;
        mode.handleInventoryMouseClick(menu.containerId,from,0,ClickType.PICKUP,player);
        mode.handleInventoryMouseClick(menu.containerId,target,1,ClickType.PICKUP,player);
        if (!menu.getCarried().isEmpty()) mode.handleInventoryMouseClick(menu.containerId,from,0,ClickType.PICKUP,player);
        UiSounds.putDown(view.pos().getCenter());
        return true;
    }

    private void equip(LocalPlayer player) {
        var inv = player.getInventory();
        if (source < 9) inv.selected = source;
        else Minecraft.getInstance().gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId,
                source, inv.selected, ClickType.SWAP, player);
    }

    private void commit(double x, double y) {
        var mc = Minecraft.getInstance();
        if (mc.gameMode == null || !valid(mc.player)) { clear(); return; }
        if (covers(view,x,y) || StationPicking.overBook(view,x,y)) { flyBack(x,y); return; }
        var point = view.screenOn((float)(x / mc.screen.width), (float)(y / mc.screen.height),
                station.surfaceHeight(view)).orElse(null);
        boolean rayPick = StationPicking.handles(station);
        if (!rayPick && (!station.contains(view,point) || tray != null && !tray.accepts(tray.slotAt(point),unit))) {
            flyBack(x,y);
            return;
        }
        BooleanSupplier use = rayPick ? () -> StationPicking.drop(station,view,x,y) : () -> drop.test(point);
        boolean applied;
        var preview = FocusInput.get().carried();
        dropPreview = preview != null && preview.inWorld()
                ? new DropPreview(new Vector3f(preview.stationPos()), new Vector3f(preview.lean()), preview.size()) : null;
        try {
            if (tool.test(unit) && !BoardAssembly.isActive(view)) {
                equip(mc.player);
                applied = ItemStack.isSameItemSameComponents(unit, mc.player.getMainHandItem()) && use.getAsBoolean();
            } else applied = switch (station) {
                case STEAM, SPIT, MILL, TRAY -> NativeCookingUse.useOneFromSlot(mc.player,source,unit,use);
                default -> NativeCookingUse.useFromSlot(mc.player,source,unit,use);
            };
        } finally {
            dropPreview = null;
        }
        if (applied) clear();
        else flyBack(x,y);
    }

    private void flyBack(double x, double y) {
        if (!valid(Minecraft.getInstance().player)) { clear(); return; }
        var carried = FocusInput.get().carried();
        var from = new Vector2f((float)x,(float)y);
        if (carried != null && carried.inWorld()) {
            var at = carried.stationPos();
            DiegesisClient.toScreen(view.toWorld(at.x(),at.y(),at.z())).ifPresent(from::set);
        }
        returnX = from.x;
        returnY = from.y;
        returning = Util.getNanos();
        releasedAtEdge = atEdge(x,y);
        latched = false;
    }

    private Component modeLabel() {
        return Component.translatable(BoardAssembly.isActive(view) ? "kitchenhands.board.to_cut" : "kitchenhands.board.to_build",
                KitchenView.BOARD_MODE.getTranslatedKeyMessage());
    }
    private int modeLeft() {
        var mc = Minecraft.getInstance();
        return mc.getWindow().getGuiScaledWidth() - 18 - mc.font.width(modeLabel());
    }
    private int top() {
        int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        return Mth.clamp(DrawerAccess.kitchenhands$panelY(), 20, height - 4);
    }
    private int modeTop() {
        var mc = Minecraft.getInstance();
        int edge = mc.getWindow().getGuiScaledWidth()/2 + 84;
        return modeLeft() >= edge ? top() : top()-32;
    }
    private boolean onMode(double x,double y) {
        return station == KitchenHands.Station.BOARD && x >= modeLeft()
                && x < Minecraft.getInstance().getWindow().getGuiScaledWidth()-6 && y >= modeTop() && y < modeTop()+17;
    }
    @Override public boolean beside() { return true; }
    @Override public boolean contains(double x,double y) { return onMode(x,y); }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button != 0 || !onMode(x,y)) return false;
        BoardAssembly.toggle(view);
        return true;
    }

    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (source >= 0 && !valid(mc.player)) clear();
        if (returning != 0) {
            float t = Mth.clamp((Util.getNanos()-returning)/180_000_000f,0,1);
            var end = FocusScreen.slotCenter(source);
            if (t >= 1 || end[0] < 0) clear();
            else {
                float ease = t*t*(3-2*t);
                var pose = graphics.pose();
                pose.pushPose();
                pose.translate(Mth.lerp(ease,returnX,end[0])-8,Mth.lerp(ease,returnY,end[1])-8,0);
                graphics.renderItem(unit,0,0);
                pose.popPose();
            }
        } else if (tray != null && draggingItem() && !covers(view,mouseX,mouseY)) {
            var p = view.screenOn((float)mouseX/graphics.guiWidth(),(float)mouseY/graphics.guiHeight(),station.surfaceHeight(view)).orElse(null);
            if (station.contains(view,p)) {
                int slot = tray.slotAt(p);
                tray.outline(graphics,slot,tray.accepts(slot,unit));
            }
        }
        int center = graphics.guiWidth()/2, y = top();
        var current = FocusScreen.slotCenter(mc.player.getInventory().selected);
        if (current[0] >= 0) graphics.fill(current[0]-8,current[1]+8,current[0]+8,current[1]+9,0xffffda88);
        var hint = station == KitchenHands.Station.BOARD ? BoardAssembly.feedback(view) : null;
        if (hint == null && BoardAssembly.isActive(view)) hint = Component.translatable("kitchenhands.board.assemble_hint");
        if (hint == null) hint = KitchenHints.forStation(station,view);
        graphics.drawCenteredString(mc.font,hint,center,y-12,0xfff4f1e8);
        if (station == KitchenHands.Station.MILL
                && view.level().getBlockEntity(view.pos()) instanceof com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.MillstoneBlockEntity mill
                && mill.hasEntity() && !mill.getInput().isEmpty()) {
            int filled = Math.round(14*Mth.clamp(mill.getProgressPercent(),0f,1f));
            graphics.fill(center-28,y-18,center+28,y-16,0x995b5346);
            graphics.fill(center-28,y-18,center-28+filled*4,y-16,0xffffcb6b);
        }
        if (station == KitchenHands.Station.BOARD) {
            int x = modeLeft(), row = modeTop(), right = graphics.guiWidth()-6;
            graphics.fill(x,row,right,row+17,onMode(mouseX,mouseY) ? 0xffffda88 : 0xcc97816c);
            graphics.fill(x+1,row+1,right-1,row+16,0xee302d29);
            graphics.drawCenteredString(mc.font,modeLabel(),(x+right)/2,row+4,0xfff4f1e8);
        }
    }
}
