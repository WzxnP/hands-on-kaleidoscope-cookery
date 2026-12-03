package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.FlexStockpotRecipe;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.recipe.StockpotRecipe;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.serializer.StockpotRecipeSerializer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.DiegesisParticles;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.joml.Vector3f;

/** PotBehavior's serving dip from Hands-On Delight, triggered by Cookery's portion and inventory updates. */
public final class StockpotServing implements StationBehavior, NodePainter {
    public interface RecipeAccess { ResourceLocation kitchenhands$servingRecipe(); }
    static final String NODE = "serving_dish";
    private static StockpotServing active;
    private final ArrayDeque<Serving> queue = new ArrayDeque<>();
    private final StationView view;
    private Serving taking, current;
    private float age, droplets;
    private ItemStack shown = ItemStack.EMPTY;

    private static final class Serving {
        final int portions, slot, hand, brothColor;
        final float x, z, surface;
        final long created = Util.getMillis();
        ItemStack carrier, result = ItemStack.EMPTY;
        int[] previous;
        boolean portionConfirmed, itemConfirmed;

        Serving(StationView view, StockpotBlockEntity pot, Vector3f at, ItemStack held) {
            var player = Minecraft.getInstance().player;
            portions = pot.getTakeoutCount();
            brothColor = 0xff000000 | (pot.visuals == null ? 0xc4a26a : pot.visuals.finishedBubbleColor());
            // Same surface heights as the native soup renderer immediately before removal.
            surface = soupY(pot);
            slot = player.getInventory().selected;
            hand = player.getMainArm() == HumanoidArm.RIGHT ? -1 : 1;
            var dip = view.cursorOn(surface).orElse(at);
            x = Mth.clamp(dip.x,5.5f,10.5f);
            z = Mth.clamp(dip.z,5.5f,10.5f);
            carrier = held.copyWithCount(1);
        }
    }

    StockpotServing(StationView view) { this.view = view; }

    private static float soupY(StockpotBlockEntity pot) {
        return StockpotContents.servingHeight(pot,16 * (pot.getSyrupUses() > 0 ? 0.13f + pot.getSyrupUses()/30f
                : 0.065f + 0.315f*pot.getTakeoutCount()/Math.max(1,Math.min(pot.getResult().getCount(),9))));
    }

    private static Ingredient carrier(StationView view, StockpotBlockEntity pot) {
        var recipeId = ((RecipeAccess) pot).kitchenhands$servingRecipe();
        var recipe = view.level().getRecipeManager().byKey(recipeId).orElse(null);
        if (recipe != null) {
            if (recipe.value() instanceof StockpotRecipe simple) return simple.carrier();
            if (recipe.value() instanceof FlexStockpotRecipe flex) return flex.carrier();
        }
        return StockpotRecipeSerializer.DEFAULT_CARRIER;
    }

    static Component hint(StationView view, StockpotBlockEntity pot) {
        int remaining = pot.getTakeoutCount();
        if (pot.getSyrupUses() > 0) return Component.translatable("kitchenhands.step.soup.skewer", remaining);
        var carrier = carrier(view,pot);
        if (carrier.isEmpty()) return Component.translatable("kitchenhands.step.soup.lift", remaining);
        var choices = carrier.getItems();
        var player = Minecraft.getInstance().player;
        if (player!=null && player.getMainHandItem().isEmpty() && findCarrier(player,carrier)>=0)
            return Component.translatable("kitchenhands.step.soup.offer",remaining);
        return choices.length > 0 ? Component.translatable("kitchenhands.step.soup.dip", choices[0].getHoverName(), remaining)
                : Component.translatable("kitchenhands.step.soup.serve");
    }
    @Override public void onSceneReady(StationView view) {
        view.node(NODE).ifPresent(n -> { n.setPainter(this); n.setVisible(false); });
    }
    @Override public void onOpen(StationView view) { active = this; }
    @Override public void onClose(StationView view) {
        if (active == this) active = null;
        queue.clear();
        taking = current = null;
        hide();
    }
    private void hide() {
        shown = ItemStack.EMPTY;
        view.node(NODE).ifPresent(n -> n.setVisible(false));
    }

    private static int findCarrier(LocalPlayer player, Ingredient carrier) {
        if (carrier.isEmpty() || player.containerMenu!=player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) return -1;
        for (int i=0;i<36;i++) if (carrier.test(player.getInventory().getItem(i))) return i;
        return -1;
    }

    // PotBehavior offers an actual inventory bowl at the visible soup surface, within the pot mouth.
    private static Vector3f overSoup(StationView view, StockpotBlockEntity pot) {
        var at=view.cursorOn(soupY(pot)+1.5f).orElse(null);
        return at!=null && Math.abs(at.x-8)<5 && Math.abs(at.z-8)<5 ? at : null;
    }

    static boolean use(StationView view, Vector3f at, ItemStack held, boolean alternate, BooleanSupplier nativeUse) {
        var serving = active;
        if (serving == null || serving.view != view || !view.isFocused()
                || !(view.level().getBlockEntity(view.pos()) instanceof StockpotBlockEntity pot)
                || pot.hasLid() || pot.getStatus()!=3 || pot.getTakeoutCount()<=0)
            return StockpotContents.use(view, at, held, nativeUse);
        var player=Minecraft.getInstance().player;
        if (player==null) return false;
        int offered = !alternate && held.isEmpty() && pot.getSyrupUses()==0 && overSoup(view,pot)!=null
                ? findCarrier(player,carrier(view,pot)) : -1;
        var vessel=offered<0 ? held : player.getInventory().getItem(offered);
        var order = new Serving(view,pot,at,vessel);
        int heldCount = vessel.getCount();
        serving.taking = order;
        try {
            boolean used = NativeCookingUse.useFromSlot(player,offered,order.carrier,nativeUse);
            if (used && !order.result.isEmpty() && pot.getTakeoutCount()==order.portions-1) {
                if (offered<0 && vessel.getCount()==heldCount) order.carrier = ItemStack.EMPTY;
                serving.queue.addLast(order);
            }
            return used;
        } finally {
            serving.taking = null;
        }
    }

    // Called immediately before Cookery awards its actual stack, including syrup variants and quality components.
    public static void award(ItemStack result) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread() || active == null || active.taking == null || mc.player == null) return;
        var order = active.taking;
        order.result = result.copyWithCount(1);
        InventoryMenu inventory = mc.player.inventoryMenu;
        order.previous = new int[inventory.slots.size()];
        for (int slot=0; slot<order.previous.length; slot++) {
            var old = inventory.getSlot(slot).getItem();
            if (ItemStack.isSameItemSameComponents(result,old)) order.previous[slot] = old.getCount();
        }
    }

    public static void portions(BlockPos pos, int count) {
        if (active == null || !active.view.pos().equals(pos)) return;
        for (var order : active.queue) {
            if (count < order.portions) order.portionConfirmed = true;
        }
    }

    public static void received(int slot, ItemStack stack) {
        if (active == null || stack.isEmpty() || slot<0) return;
        int claimed = 0;
        for (var order : active.queue) {
            if (slot >= order.previous.length || !ItemStack.isSameItemSameComponents(stack,order.result)) continue;
            order.previous[slot] = Math.max(order.previous[slot], claimed);
            if (!order.itemConfirmed && stack.getCount() > order.previous[slot]) {
                claimed = order.previous[slot] + 1;
                order.itemConfirmed = true;
            }
        }
    }

    @Override public void frame(StationView view, float dt) {
        if (active != this || !view.isFocused()) return;
        var player = Minecraft.getInstance().player;
        if (player == null || !(view.level().getBlockEntity(view.pos()) instanceof StockpotBlockEntity pot) || pot.hasLid()) {
            queue.clear();
            current = null;
            hide();
            return;
        }
        int slot = player.getInventory().selected;
        queue.removeIf(s -> s.slot != slot || (!s.portionConfirmed || !s.itemConfirmed) && Util.getMillis()-s.created > 3500);
        if (current != null && current.slot != slot) {
            current = null;
            hide();
        }
        if (current == null) {
            var it = queue.iterator();
            while (it.hasNext()) {
                var order = it.next();
                if (order.itemConfirmed && order.portionConfirmed) {
                    current = order;
                    it.remove();
                    break;
                }
            }
            if (current == null) {
                var at = player.getMainHandItem().isEmpty() && queue.isEmpty() && pot.getStatus()==3 && pot.getTakeoutCount()>0
                        && pot.getSyrupUses()==0 ? overSoup(view,pot) : null;
                int offer = at==null ? -1 : findCarrier(player,carrier(view,pot));
                if (offer<0) { hide(); return; }
                shown=player.getInventory().getItem(offer);
                view.node(NODE).ifPresent(node->{
                    node.setVisible(true);
                    node.moveTo(at.x,at.y,at.z,0);
                    node.rotateTo(0,0,0,0);
                    node.scaleTo(4.5f,0);
                });
                return;
            }
            age = current.carrier.isEmpty() ? 0.14f : 0;
            droplets = 0;
        }
        var order = current;
        age += Mth.clamp(dt,0,0.08f);
        if (age >= 0.78f) {
            current = null;
            hide();
            return;
        }
        float under = order.surface - 0.4f;
        float top = Math.max(9.4f,order.surface+3);
        float x = order.x, y, z = order.z, pitch, size = 4.5f;
        if (age < 0.14f) {
            float k = age/0.14f;
            shown = order.carrier;
            y = Mth.lerp(k*k,top,under);
            pitch = 25*k;
        } else {
            shown = order.result;
            float k = 1 - (1 - Math.min(1,(age-0.14f)/0.26f))*(1 - Math.min(1,(age-0.14f)/0.26f));
            y = Mth.lerp(k,under,top);
            pitch = 25*(1-k);
            if (age>0.48f) {
                float go = (age-0.48f)/0.30f;
                go = go*go*(3-2*go);
                x = Mth.lerp(go,x,8 + order.hand*5);
                y = Mth.lerp(go,y,12.5f);
                z = Mth.lerp(go,z,-1.5f);
                size *= 1-go;
            }
            if (!order.carrier.isEmpty() && y > order.surface + 1 && age < 0.59f) {
                droplets += Math.min(dt, 0.08f) * 14;
                if (droplets >= 1) {
                    view.spawnParticles(DiegesisParticles.DROPLET, new Vector3f(x,y-1,z),
                            new Vector3f(0,-2,0), 0.6f, (int)droplets, order.brothColor);
                    droplets -= (int)droplets;
                }
            }
        }
        var node = view.node(NODE).orElse(null);
        if (node == null) return;
        node.setVisible(true);
        node.moveTo(x,y,z,0);
        // Tilt the native food sprite toward the elevated camera as the filled dish clears the rim.
        node.rotateTo(-30+pitch,180+order.hand*12,order.hand*5,0);
        node.scaleTo(size,0);
    }

    @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        if (!shown.isEmpty()) mc.getItemRenderer().renderStatic(shown,ItemDisplayContext.NONE,light,
                OverlayTexture.NO_OVERLAY,poses,DiegesisClient.items(buffers),view.level(),0);
    }
}
