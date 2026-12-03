package local.kitchenhands.mixin;

import local.kitchenhands.StockpotServing;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.inventory.InventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class StockpotReceiptMixin {
    @Inject(method = "handleBlockEntityData", at = @At("TAIL"))
    private void kitchenhands$confirmPortion(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        var tag = packet.getTag();
        if (tag != null && tag.contains("TakeoutCount")) StockpotServing.portions(packet.getPos(), tag.getInt("TakeoutCount"));
    }

    @Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
    private void kitchenhands$confirmItem(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        int id = packet.getContainerId(), slot = packet.getSlot();
        if (id == 0) StockpotServing.received(slot, packet.getItem());
        else if (id == -2 && slot >= 0 && slot < 36) {
            StockpotServing.received(slot < 9 ? InventoryMenu.USE_ROW_SLOT_START + slot : slot, packet.getItem());
        }
    }

    @Inject(method = "handleContainerContent", at = @At("TAIL"))
    private void kitchenhands$confirmInventory(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        if (packet.getContainerId() == 0) {
            var slots = packet.getItems();
            for (int i = 0; i < slots.size(); i++) StockpotServing.received(i, slots.get(i));
        }
    }
}
