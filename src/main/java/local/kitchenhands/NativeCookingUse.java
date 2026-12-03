package local.kitchenhands;

import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;

/** Scopes native prediction to one cooker action, including the matching use packet. */
public final class NativeCookingUse {
    private static final ThreadLocal<NativeCookingUse> CURRENT = new ThreadLocal<>();
    private final BlockPos pos;
    private boolean rejected;

    private NativeCookingUse(BlockPos pos) { this.pos = pos; }

    static boolean active() { return CURRENT.get() != null; }

    static boolean useOneFromSlot(LocalPlayer player, int slot, ItemStack expected, BooleanSupplier nativeUse) {
        if (player.getInventory().getItem(slot).getCount() <= 1)
            return useFromSlot(player, slot, expected, nativeUse);
        var menu = player.inventoryMenu;
        // Prefer a regular inventory slot, which can also keep a returned container.
        // When the pack is full, an empty crafting input can hold the remainder.
        int stagingSlot = stagingSlot(player, slot);
        return useFromSlot(player, slot, expected, () -> {
            int hand = 36 + player.getInventory().selected;
            var mode = Minecraft.getInstance().gameMode;
            int menuId = menu.containerId;
            mode.handleInventoryMouseClick(menuId, hand, 0, ClickType.PICKUP, player);
            mode.handleInventoryMouseClick(menuId, hand, 1, ClickType.PICKUP, player);
            if (stagingSlot >= 0) mode.handleInventoryMouseClick(menuId, stagingSlot, 0, ClickType.PICKUP, player);
            try {
                return player.getMainHandItem().getCount() == 1
                        && ItemStack.isSameItemSameComponents(expected, player.getMainHandItem())
                        && nativeUse.getAsBoolean();
            } finally {
                // If even the crafting grid was occupied, the rest stayed on the real
                // cursor during the block action. In both paths this click restores it.
                if (stagingSlot >= 0) mode.handleInventoryMouseClick(menuId, stagingSlot, 0, ClickType.PICKUP, player);
                mode.handleInventoryMouseClick(menuId, hand, 0, ClickType.PICKUP, player);
                // Put any returned container in the reserved inventory slot. If every slot
                // was occupied, the vanilla outside click returns it at the player's feet.
                mode.handleInventoryMouseClick(menuId, stagingSlot < 0 ? -999 : stagingSlot, 0, ClickType.PICKUP, player);
                if (stagingSlot >= 1 && stagingSlot <= 4) {
                    // Only a full pack uses a crafting input. The server can produce a
                    // container even when the client predicted none. Try to merge it into
                    // inventory first and drop whatever the server couldn't fit.
                    mode.handleInventoryMouseClick(menuId, stagingSlot, 0, ClickType.QUICK_MOVE, player);
                    mode.handleInventoryMouseClick(menuId, stagingSlot, 1, ClickType.THROW, player);
                }
            }
        });
    }

    private static int stagingSlot(LocalPlayer player, int source) {
        var inventory = player.getInventory();
        for (int i = 9; i < 45; i++) {
            int slot = i < 36 ? i : i - 36;
            if (slot != source && slot != inventory.selected && inventory.getItem(slot).isEmpty()) return i;
        }
        for (int i = 1; i <= 4; i++) if (!player.inventoryMenu.getSlot(i).hasItem()) return i;
        return -1;
    }

    static boolean useFromSlot(LocalPlayer player, int slot, ItemStack expected, BooleanSupplier nativeUse) {
        if (slot < 0) return nativeUse.getAsBoolean();
        var inventory = player.getInventory();
        int selected = inventory.selected;
        var mode = Minecraft.getInstance().gameMode;
        if (player.containerMenu != player.inventoryMenu || mode == null || !player.inventoryMenu.getCarried().isEmpty()
                || !ItemStack.isSameItemSameComponents(expected, inventory.getItem(slot))) return false;
        // Slots 9–35 have the same index in the player menu and inventory. Use the vanilla
        // swap/use/swap packet order so the server applies durability and stack changes.
        boolean pack = slot >= 9;
        if (pack) mode.handleInventoryMouseClick(player.inventoryMenu.containerId, slot, selected, ClickType.SWAP, player);
        else inventory.selected = slot;
        try {
            return ItemStack.isSameItemSameComponents(expected, player.getMainHandItem()) && nativeUse.getAsBoolean();
        } finally {
            if (pack) mode.handleInventoryMouseClick(player.inventoryMenu.containerId, slot, selected, ClickType.SWAP, player);
            else inventory.selected = selected;
        }
    }

    public static boolean refuseItemFallback(InteractionHand hand, BlockHitResult hit) {
        var use = CURRENT.get();
        if (use == null || hand != InteractionHand.MAIN_HAND || !use.pos.equals(hit.getBlockPos())) return false;
        use.rejected = true;
        return true;
    }

    public static boolean skipRejectedPacket(ServerboundUseItemOnPacket packet) {
        var use = CURRENT.get();
        return use != null && use.rejected && packet.getHand() == InteractionHand.MAIN_HAND
                && use.pos.equals(packet.getHitResult().getBlockPos());
    }

    static boolean use(MultiPlayerGameMode mode, LocalPlayer player, BlockHitResult hit, boolean secondary) {
        StockpotLidMotion.expect(player, hit.getBlockPos());
        var result = click(mode, player, hit, secondary);
        if (result.shouldSwing()) player.swing(InteractionHand.MAIN_HAND);
        return result.consumesAction();
    }

    private static InteractionResult click(MultiPlayerGameMode mode, LocalPlayer player, BlockHitResult hit, boolean secondary) {
        if (active() || player.isSpectator()) return InteractionResult.PASS;
        boolean changeShift = secondary && !player.isShiftKeyDown();
        CURRENT.set(new NativeCookingUse(hit.getBlockPos()));
        try {
            if (changeShift) {
                player.input.shiftKeyDown = true;
                player.connection.send(new ServerboundPlayerCommandPacket(player,
                        ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
            }
            return mode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        } finally {
            CURRENT.remove();
            if (changeShift) {
                player.input.shiftKeyDown = false;
                player.connection.send(new ServerboundPlayerCommandPacket(player,
                        ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
            }
        }
    }
}
