package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModItems;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeacupItem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional on remote servers. The authority for a cup is the actual kettle in the level. */
@Mod(KitchenHands.ID)
public final class KettleService {
    public KettleService(IEventBus bus, ModContainer container) {
        TableCupSeats.register(bus);
        bus.addListener(KettleService::register);
        if (FMLEnvironment.dist.isClient()) new KitchenHands(bus, container);
    }

    record Pour(ResourceLocation dimension, BlockPos pos, boolean batch) implements CustomPacketPayload {
        static final Type<Pour> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, "pour"));
        static final StreamCodec<RegistryFriendlyByteBuf, Pour> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Pour::dimension, BlockPos.STREAM_CODEC, Pour::pos,
                ByteBufCodecs.BOOL, Pour::batch, Pour::new);
        @Override public Type<Pour> type() { return TYPE; }
    }

    record Served(ResourceLocation dimension, BlockPos pos, ItemStack serving, int count) implements CustomPacketPayload {
        static final Type<Served> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, "served"));
        static final StreamCodec<RegistryFriendlyByteBuf, Served> CODEC = StreamCodec.composite(ResourceLocation.STREAM_CODEC,
                Served::dimension, BlockPos.STREAM_CODEC, Served::pos, ItemStack.STREAM_CODEC, Served::serving,
                ByteBufCodecs.VAR_INT, Served::count, Served::new);
        @Override public Type<Served> type() { return TYPE; }
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Pour.TYPE, Pour.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) pour(player, payload);
        });
        registrar.playToClient(Served.TYPE, Served.CODEC, (payload, context) -> Client.served(payload));
    }

    static boolean available() { return Client.available(); }
    static void request(BlockPos pos, boolean batch) {
        Client.request(pos, batch);
    }

    private static final class Client {
        static boolean available() {
            var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
            return connection != null && connection.hasChannel(Pour.TYPE);
        }
        static void request(BlockPos pos, boolean batch) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player == null || !available()) return;
            mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(
                    mc.player.getInventory().selected));
            PacketDistributor.sendToServer(new Pour(mc.player.level().dimension().location(), pos.immutable(), batch));
        }
        static void served(Served message) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level != null && level.dimension().location().equals(message.dimension))
                TeaPour.served(message.pos, message.serving, message.count);
        }
    }

    private static void pour(ServerPlayer player, Pour request) {
        var level = player.serverLevel();
        var pos = request.pos;
        var inventory = player.getInventory();
        int cupSlot = inventory.selected;
        if (player.getMainHandItem().isEmpty()) cupSlot = inventory.findSlotMatchingItem(new ItemStack(ModItems.EMPTY_CUP.get()));
        if (cupSlot < 0) return;
        var cups = inventory.getItem(cupSlot);
        if (!level.dimension().location().equals(request.dimension) || !player.isAlive() || player.isSpectator() || !cups.is(ModItems.EMPTY_CUP.get())
                || !player.canInteractWithBlock(pos, 0) || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof TeapotBlockEntity kettle) || kettle.getStatus() != 2) return;
        var hit = level.clip(new ClipContext(player.getEyePosition(), Vec3.atBottomCenterOf(pos).add(0, 0.22, 0),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return;
        var use = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
        if (use.isCanceled() || use.getUseBlock() == TriState.FALSE || use.getUseItem() == TriState.FALSE) return;
        var contents = kettle.getResult();
        if (contents.isEmpty() || !(contents.getItem() instanceof TeacupItem)) return;
        var serving = contents.copyWithCount(1);
        int n = Math.min(contents.getCount(), request.batch ? cups.getCount() : 1);
        int filled = 0;
        while (filled < n) {
            boolean freesHand = !player.hasInfiniteMaterials() && cups.getCount() == 1;
            if (!freesHand && inventory.getFreeSlot() < 0 && inventory.getSlotWithRemainingSpace(serving) < 0) break;
            if (freesHand) {
                inventory.setItem(cupSlot, serving.copy());
            } else {
                if (!inventory.add(serving.copy())) break;
                if (!player.hasInfiniteMaterials()) cups.shrink(1);
            }
            filled++;
        }
        if (filled == 0) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("kitchenhands.tea.room"), true);
            return;
        }
        contents.shrink(filled);
        if (contents.isEmpty()) ((KettleContents) kettle).kitchenhands$empty();
        kettle.refresh();
        inventory.setChanged();
        player.containerMenu.broadcastChanges();
        PacketDistributor.sendToPlayer(player, new Served(level.dimension().location(), pos, serving, filled));
    }
}
