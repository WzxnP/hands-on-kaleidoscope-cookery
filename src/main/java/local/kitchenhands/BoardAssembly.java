package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ChoppingBoardBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import com.pockyl.diegesis.impl.client.focus.FocusController;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = KitchenHands.ID, value = Dist.CLIENT)
final class BoardAssembly implements StationBehavior, NodePainter {
    private static final int FIRST = InventoryMenu.CRAFT_SLOT_START, END = InventoryMenu.CRAFT_SLOT_END;
    private static BoardAssembly current;
    private static BoardAssembly awaitingInventory;
    private StationView view;
    private LocalPlayer owner;
    private boolean assembling;
    private final int[] source = new int[END];
    private final ItemStack[] deposited = new ItemStack[END];
    private final long[] placed = new long[END];
    private final float[] fromX = new float[END], fromZ = new float[END];
    private ItemStack served = ItemStack.EMPTY;
    private long servedAt, feedbackUntil;
    private ItemStack finished = ItemStack.EMPTY;
    private long finishAt;
    private int coverSlot = -1, layers;
    private float finishYaw;
    private boolean sandwich;
    private BreadSlices slices;
    private Component message;

    static void nodes(SceneDefinition.Builder scene) {
        scene.node(NodeDefinition.builder("assembly_layers").at(8, 2, 8).notPickable().build());
    }

    @Override public void onSceneReady(StationView v) {
        v.node("assembly_layers").ifPresent(n -> n.setPainter(this));
    }

    @Override public void onOpen(StationView v) {
        view = v;
        current = this;
        owner = Minecraft.getInstance().player;
        assembling = false;
        message = null;
        served = ItemStack.EMPTY;
        finished = ItemStack.EMPTY;
    }

    @Override public void onClose(StationView v) {
        if (assembling) leave();
        if (current == this) current = null;
    }

    @Override public void tick(StationView v) {
        if (assembling && (!(v.level().getBlockEntity(v.pos()) instanceof ChoppingBoardBlockEntity board)
                || !board.getCurrentCutStack().isEmpty())) {
            leave();
            hint("clear_board");
        }
    }

    static boolean isActive(StationView v) {
        return current != null && current.view == v && current.assembling;
    }

    static Component feedback(StationView v) {
        return current != null && current.view == v && Util.getMillis() < current.feedbackUntil ? current.message : null;
    }

    private void hint(String key) {
        message = Component.translatable("kitchenhands.assembly." + key);
        feedbackUntil = Util.getMillis() + 1600;
    }

    static void toggle(StationView v) {
        var a = current;
        if (a == null || a.view != v) return;
        KitchenBar.cancelDrag();
        if (a.assembling) {
            a.leave();
            return;
        }
        if (!(v.level().getBlockEntity(v.pos()) instanceof ChoppingBoardBlockEntity board)
                || !board.getCurrentCutStack().isEmpty()) { a.hint("clear_board"); return; }
        if (!a.menuReady() || !a.grid().isEmpty() || awaitingInventory != null) { a.hint("clear_grid"); return; }
        a.assembling = true;
        a.served = ItemStack.EMPTY;
        a.message = null;
    }

    private boolean ownsMenu() {
        var mc = Minecraft.getInstance();
        return owner != null && owner == mc.player && mc.gameMode != null && owner.containerMenu == owner.inventoryMenu;
    }

    private boolean menuReady() {
        return ownsMenu() && owner.inventoryMenu.getCarried().isEmpty();
    }

    static List<ItemStack> inGrid(StationView v) {
        return isActive(v) && current.ownsMenu() ? current.grid() : List.of();
    }

    private ArrayList<ItemStack> grid() {
        var items = new ArrayList<ItemStack>(4);
        for (int i = FIRST; i < END; i++) {
            var item = owner.inventoryMenu.getSlot(i).getItem();
            if (!item.isEmpty()) items.add(item);
        }
        return items;
    }

    @Override public void onEvent(StationView v, SceneEvent event) {
        if (!isActive(v) || !(event instanceof SceneEvent.Stroke s) || !s.node().equals("surface")
                || s.phase() != SceneEvent.Stroke.Phase.START || s.button() > 1 || !menuReady()) return;
        if (s.button() == 0) add(s.point().x(), s.point().z());
        else take(v.isShiftDown());
    }

    @SubscribeEvent
    public static void undoPress(ScreenEvent.MouseButtonPressed.Pre event) {
        var a = current;
        var screen = event.getScreen();
        if (a == null || !a.assembling || !a.menuReady() || event.getButton() != 1 || !a.view.isShiftDown()
                || Minecraft.getInstance().screen != screen || !DiegesisClient.isStationScreen(screen)
                || !FocusController.get().isInteractive()) return;
        double x = event.getMouseX(), y = event.getMouseY();
        if (KitchenBar.covers(a.view, x, y) || StationPicking.overBook(a.view, x, y)) return;
        var point = a.view.screenOn((float)(x / screen.width), (float)(y / screen.height), 2).orElse(null);
        if (!KitchenHands.Station.BOARD.contains(a.view, point)) return;
        // Diegesis normally reserves Shift + secondary click for its own input gestures.
        a.take(true);
        event.setCanceled(true);
    }

    static boolean dropped(StationView v, float x, float z) {
        if (!isActive(v) || !current.menuReady()) return false;
        int before = current.grid().size();
        current.add(x, z);
        return current.grid().size() > before;
    }

    private void click(int slot, int button, ClickType type) {
        Minecraft.getInstance().gameMode.handleInventoryMouseClick(owner.inventoryMenu.containerId, slot, button, type, owner);
    }

    private void add(float x, float z) {
        var item = owner.getMainHandItem();
        if (item.isEmpty()) return;
        var items = grid();
        int slot = FIRST;
        while (slot < END && !owner.inventoryMenu.getSlot(slot).getItem().isEmpty()) slot++;
        if (slot >= END) { hint("full"); return; }
        items.add(item);
        boolean valid = BoardAssemblyRecipes.choices(view).stream().anyMatch(r ->
                accepts(items, r.value().getIngredients(), 0, 0));
        if (!valid) { hint("wrong"); return; }
        int from = InventoryMenu.USE_ROW_SLOT_START + owner.getInventory().selected;
        click(from, 0, ClickType.PICKUP);
        click(slot, 1, ClickType.PICKUP);
        if (!owner.inventoryMenu.getCarried().isEmpty()) click(from, 0, ClickType.PICKUP);
        if (owner.inventoryMenu.getSlot(slot).getItem().isEmpty()) return;
        source[slot] = from;
        deposited[slot] = owner.inventoryMenu.getSlot(slot).getItem().copy();
        placed[slot] = Util.getMillis();
        finished = ItemStack.EMPTY;
        fromX[slot] = Mth.clamp(x - 8, -5, 5);
        fromZ[slot] = Mth.clamp(z - 8, -5, 5);
        message = null;
        served = ItemStack.EMPTY;
        owner.playSound(SoundEvents.ITEM_FRAME_ADD_ITEM, 0.5f, 1.05f + slot * 0.05f);
    }

    // A partial shapeless recipe must assign each displayed layer to a different ingredient.
    // Some data packs use overlapping tags; a greedy first match can reject a valid final layer.
    private static boolean accepts(List<ItemStack> items, List<Ingredient> recipe, int index, int used) {
        if (items.size() > recipe.size()) return false;
        if (index == items.size()) return true;
        for (int i = 0; i < recipe.size(); i++) {
            int bit = 1 << i;
            if ((used & bit) == 0 && recipe.get(i).test(items.get(index)) && accepts(items, recipe, index + 1, used | bit))
                return true;
        }
        return false;
    }

    private void take(boolean undo) {
        var menu = owner.inventoryMenu;
        var items = grid();
        if (items.isEmpty()) return;
        if (!undo) {
            var match = BoardAssemblyRecipes.choices(view).stream().filter(menu::recipeMatches).findFirst();
            if (match.isPresent()) {
                var result = menu.getSlot(InventoryMenu.RESULT_SLOT).getItem();
                if (result.isEmpty() || !ItemStack.isSameItemSameComponents(result,
                        match.get().value().getResultItem(view.level().registryAccess()))) { hint("waiting"); return; }
                var before = result.copy();
                click(InventoryMenu.RESULT_SLOT, 0, ClickType.QUICK_MOVE);
                if (grid().size() == items.size()) { hint("room"); return; }
                served = before;
                finished = ItemStack.EMPTY;
                servedAt = Util.getMillis();
                java.util.Arrays.fill(deposited, null);
                message = null;
                return;
            }
        }
        for (int slot = END - 1; slot >= FIRST; slot--) {
            if (!menu.getSlot(slot).getItem().isEmpty()) { returnLayer(slot); break; }
        }
        finished = ItemStack.EMPTY;
        message = null;
    }

    private void returnLayer(int slot) {
        var menu = owner.inventoryMenu;
        var item = menu.getSlot(slot).getItem();
        if (item.isEmpty()) return;
        int from = source[slot];
        if (from >= InventoryMenu.USE_ROW_SLOT_START && from < InventoryMenu.USE_ROW_SLOT_END) {
            var original = menu.getSlot(from).getItem();
            if (original.isEmpty() || (ItemStack.isSameItemSameComponents(original, item)
                    && original.getCount() + item.getCount() <= original.getMaxStackSize())) {
                click(slot, 0, ClickType.PICKUP);
                click(from, 0, ClickType.PICKUP);
                return;
            }
        }
        click(slot, 0, ClickType.QUICK_MOVE);
    }

    private void leave() {
        assembling = false;
        served = ItemStack.EMPTY;
        finished = ItemStack.EMPTY;
        message = null;
        if (!ownsMenu()) {
            if (owner == Minecraft.getInstance().player && owner != null) awaitingInventory = this;
            return;
        }
        if (menuReady()) for (int i = END - 1; i >= FIRST; i--) returnLayer(i);
        // Vanilla returns any leftover crafting stacks (including container remainders).
        // Its normal close path drops overflow at the player when every inventory slot is full.
        if (!owner.inventoryMenu.getCarried().isEmpty() || !grid().isEmpty()) owner.closeContainer();
    }

    @SubscribeEvent
    public static void returnAfterMenuChange(ClientTickEvent.Post event) {
        if (current != null && current.assembling && !current.ownsMenu()) current.leave();
        var a = awaitingInventory;
        if (a == null) return;
        if (a.owner != Minecraft.getInstance().player) { awaitingInventory = null; return; }
        // Another mod may open a server menu before the station's close callback. Never
        // send an inventory click to that menu; wait until the original inventory is active.
        if (!a.menuReady()) return;
        for (int slot = END - 1; slot >= FIRST; slot--) {
            var old = a.deposited[slot];
            var input = a.owner.inventoryMenu.getSlot(slot);
            if (old == null || !ItemStack.matches(old, input.getItem())) continue;
            a.returnLayer(slot);
            if (!input.getItem().isEmpty()) a.click(slot, 1, ClickType.THROW);
        }
        awaitingInventory = null;
    }

    @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
        if (!assembling || !ownsMenu()) return;
        long now = Util.getMillis();
        finishState(now);
        float age = finished.isEmpty() ? -1 : Math.max(0, now - finishAt) / 1000f;
        float merge = smooth((age - 0.42f) / 0.28f);
        float press = age > 0.32f && age < 0.42f ? Mth.sin(Mth.PI * (age - 0.32f) / 0.10f) : 0;
        // BoardBehavior.arrives brings each real ingredient down onto the previous layer.
        int index = 0;
        int topping = 0;
        boolean platter = false;
        for (int slot = FIRST; slot < END; slot++) {
            var stack = owner.inventoryMenu.getSlot(slot).getItem();
            if (stack.is(Items.BOWL) || stack.is(Items.MELON_SLICE) || stack.is(Items.COOKED_BEEF)) platter = true;
        }
        for (int slot = FIRST; slot < END; slot++) {
            if (merge >= 1) break;
            var item = owner.inventoryMenu.getSlot(slot).getItem();
            if (item.isEmpty()) continue;
            float t = Mth.clamp((now - placed[slot]) / 270f, 0, 1);
            float fall = (1-t) * (1-t);
            float turn = index % 2 == 0 ? -9 : 12;
            float x = (index % 2 == 0 ? -0.45f : 0.45f), z = (index % 3 - 1) * 0.3f;
            float height = 0.5f + index * 0.68f;
            float size = index == 0 ? 8.3f : 7.4f;
            if (platter) {
                if (item.is(Items.BOWL)) {
                    x = z = 0;
                    size = 9.8f;
                    height = 0.5f;
                } else {
                    float angle = topping++ * Mth.TWO_PI / 3;
                    x = 2.0f * Mth.cos(angle);
                    z = 1.6f * Mth.sin(angle);
                    size = 4.8f;
                    height = 1.1f + topping * 0.15f;
                }
            }
            boolean cover = slot == coverSlot && !finished.isEmpty();
            float gather = age < 0 ? 0 : Mth.clamp(age / 0.42f, 0, 1);
            if (sandwich && cover) height = Mth.lerp(gather, height, 0.5f);
            if (!sandwich) {
                float gatherBy = platter ? 0.22f : 0.7f;
                x *= 1 - gatherBy*gather;
                z *= 1 - gatherBy*gather;
            }
            float rise = age < 0 ? 0 : age < 0.16f ? smooth(age / 0.16f)
                    : 1 - smooth((age - 0.16f) / 0.16f);
            if (cover && !sandwich) height += 1.8f * rise;
            float shrink = 1 - 0.95f * merge;
            poses.pushPose();
            poses.translate(Mth.lerp(fall, x, fromX[slot])*shrink, (height + 4.5f * fall)*(1 - 0.9f*merge) - 0.26f*press, Mth.lerp(fall, z, fromZ[slot])*shrink);
            poses.mulPose(Axis.YP.rotationDegrees(turn));
            if (cover && sandwich && slices != null) {
                slices.draw(poses, buffers, light, false, size*shrink);
                float stackHeight = layers*0.68f;
                float up = age < 0.16f ? stackHeight*smooth(age / 0.16f) : stackHeight;
                poses.translate(0, (up + 3*rise)*shrink, 0);
                slices.draw(poses, buffers, light, true, size*shrink);
            } else {
                poses.mulPose(Axis.XP.rotationDegrees(-90 + 52*fall + (cover ? 58*rise : 0)));
                render(item, poses, buffers, light, size*shrink);
            }
            poses.popPose();
            index++;
        }
        if (merge > 0) drawResult(finished, poses, buffers, light, 8.5f*merge, 0);
        if (served.isEmpty()) return;
        float t = Mth.clamp((now - servedAt) / 340f, 0, 1);
        if (t >= 1) { served = ItemStack.EMPTY; return; }
        drawResult(served, poses, buffers, light, 8.5f*(1-t*t), 3.2f*t);
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t*t*(3-2*t);
    }

    private void finishState(long now) {
        var menu = owner.inventoryMenu;
        var result = menu.getSlot(InventoryMenu.RESULT_SLOT).getItem();
        if (result.isEmpty()) { finished = ItemStack.EMPTY; return; }
        if (!finished.isEmpty() && ItemStack.matches(finished, result)) return;
        finished = ItemStack.EMPTY;
        if (BoardAssemblyRecipes.choices(view).stream().noneMatch(r -> menu.recipeMatches(r)
                && ItemStack.isSameItemSameComponents(result, r.value().getResultItem(view.level().registryAccess())))) return;
        finished = result.copy();
        String dish = BuiltInRegistries.ITEM.getKey(result.getItem()).getPath();
        sandwich = dish.endsWith("sandwich") || dish.equals("hamburger");
        finishAt = now;
        var look = Minecraft.getInstance().gameRenderer.getMainCamera().getLookVector();
        var x = view.facing().getClockWise();
        var z = view.facing().getOpposite();
        finishYaw = (float)Math.toDegrees(Math.atan2(-look.x()*x.getStepX()-look.z()*x.getStepZ(),
                -look.x()*z.getStepX()-look.z()*z.getStepZ())) - 12;
        coverSlot = -1;
        layers = 0;
        for (int slot = FIRST; slot < END; slot++) {
            var layer = menu.getSlot(slot).getItem();
            if (layer.isEmpty()) continue;
            layers++;
            finishAt = Math.max(finishAt, placed[slot] + 230);
            String name = BuiltInRegistries.ITEM.getKey(layer.getItem()).getPath();
            if (sandwich && (layer.is(Items.BREAD) || name.contains("bread") || name.endsWith("bun"))) {
                coverSlot = slot;
                var mc = Minecraft.getInstance();
                var sprite = mc.getItemRenderer().getModel(layer, mc.level, owner, 0).getParticleIcon();
                if (slices == null || slices.sprite != sprite) slices = new BreadSlices(sprite);
            } else if (!sandwich && (layer.is(Items.LILY_PAD) || layer.is(Items.BAMBOO) || name.contains("dough"))) {
                coverSlot = slot;
            }
        }
    }

    private void drawResult(ItemStack stack, PoseStack poses, MultiBufferSource buffers, int light, float size, float lift) {
        var mc = Minecraft.getInstance();
        boolean solid = mc.getItemRenderer().getModel(stack, mc.level, owner, 0).isGui3d();
        poses.pushPose();
        poses.translate(0, 0.45f + lift + (solid ? size/2 : 0), 0);
        poses.mulPose(Axis.YP.rotationDegrees(solid ? -12 : finishYaw));
        if (!solid) poses.mulPose(Axis.XP.rotationDegrees(-90+6*lift));
        render(stack, poses, buffers, light, size);
        poses.popPose();
    }

    private void render(ItemStack item, PoseStack poses, MultiBufferSource buffers, int light, float size) {
        poses.scale(size, size, size);
        Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.NONE, light,
                OverlayTexture.NO_OVERLAY, poses, DiegesisClient.items(buffers), owner.level(), 0);
    }
}
