package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.EmptyCupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Cookery owns all drinks and inventories. The attachment records which physical cups hold its servings. */
public final class TableCupSeats {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, KitchenHands.ID);
    private static final Supplier<AttachmentType<CompoundTag>> SEATS = ATTACHMENTS.register("table_cups", () ->
            AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC, tag -> !tag.isEmpty()).build());
    private record Target(BlockPos pos, int seat, ServerLevel level, long tick) {}
    private static final Map<ServerPlayer, Target> targets = new WeakHashMap<>();
    private static final ThreadLocal<Target> pouring = new ThreadLocal<>();

    private record Aim(BlockPos pos, int seat) implements CustomPacketPayload {
        static final Type<Aim> TYPE = new Type<>(id("table_aim"));
        static final StreamCodec<RegistryFriendlyByteBuf, Aim> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Aim::pos, ByteBufCodecs.VAR_INT, Aim::seat, Aim::new);
        @Override public Type<Aim> type() { return TYPE; }
    }
    private record Seats(ResourceLocation dimension, BlockPos pos, int state, int mask, int pouredSeat) implements CustomPacketPayload {
        static final Type<Seats> TYPE = new Type<>(id("table_seats"));
        static final StreamCodec<RegistryFriendlyByteBuf, Seats> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Seats::dimension, BlockPos.STREAM_CODEC, Seats::pos,
                ByteBufCodecs.VAR_INT, Seats::state, ByteBufCodecs.VAR_INT, Seats::mask,
                ByteBufCodecs.VAR_INT, Seats::pouredSeat, Seats::new);
        @Override public Type<Seats> type() { return TYPE; }
    }
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, name); }

    static void register(IEventBus bus) {
        ATTACHMENTS.register(bus);
        bus.addListener(TableCupSeats::payloads);
        NeoForge.EVENT_BUS.addListener(TableCupSeats::watch);
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        var packets = event.registrar("1").optional();
        packets.playToClient(Seats.TYPE, Seats.CODEC, (message, context) -> Client.receive(message));
        packets.playToServer(Aim.TYPE, Aim.CODEC, (message, context) -> {
            if (context.player() instanceof ServerPlayer player && message.seat >= 0 && message.seat < 4
                    && player.canInteractWithBlock(message.pos, 0) && !player.isSpectator()) {
                var level = player.serverLevel();
                targets.put(player, new Target(message.pos, message.seat, level, level.getGameTime()));
            }
        });
    }

    static void aim(BlockPos pos, int seat) { Client.aim(pos, seat); }
    private static final class Client {
        static void aim(BlockPos pos, int seat) {
            var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
            if (connection != null && connection.hasChannel(Aim.TYPE)) PacketDistributor.sendToServer(new Aim(pos, seat));
        }
        static void receive(Seats message) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level != null && level.dimension().location().equals(message.dimension))
                TableCupDisplay.authoritative(message.pos, Block.stateById(message.state), message.mask, message.pouredSeat);
        }
    }

    static int count(BlockState state) {
        if (state.getBlock() instanceof TeacupBlock tea) return state.getValue(tea.getCupCountProperty());
        return state.getBlock() instanceof EmptyCupBlock ? state.getValue(EmptyCupBlock.CUP_COUNT) : 0;
    }
    static int filled(BlockState state) {
        return state.getBlock() instanceof TeacupBlock tea ? state.getValue(tea.getTeaCountProperty()) : 0;
    }
    private static int first(int n) { return (1 << n) - 1; }
    private static String key(BlockPos pos) { return Long.toString(pos.asLong()); }

    static int mask(ServerLevel level, BlockPos pos, BlockState state) { return mask(level.getChunkAt(pos), pos, state); }
    private static int mask(LevelChunk chunk, BlockPos pos, BlockState state) {
        int full = filled(state), size = count(state);
        if (full == 0 || !chunk.hasData(SEATS)) return first(full);
        int seats = chunk.getData(SEATS).getByte(key(pos)) & first(size);
        return Integer.bitCount(seats) == full ? seats : first(full);
    }

    private static Target target(ServerPlayer player, BlockPos pos) {
        var target = targets.get(player);
        return target != null && target.level == player.serverLevel() && target.pos.equals(pos)
                && target.level.getGameTime() - target.tick < 10 ? target : null;
    }
    public static boolean reject(ServerPlayer player, BlockPos pos, BlockState state) {
        var target = target(player, pos);
        if (target == null) return false;
        var drink = TeapotItem.getPourOut(player.getMainHandItem(), player.serverLevel());
        int occupied = mask(player.serverLevel(), pos, state);
        if (!drink.isEmpty() && (filled(state) == 0 || drink.is(state.getBlock().asItem()))
                && target.seat < count(state) && (occupied & (1 << target.seat)) == 0) return false;
        targets.remove(player);
        send(player, pos, state, occupied, -1);
        player.containerMenu.sendAllDataToRemote();
        return true;
    }

    /** Associate the seat with exactly the synchronous native write that spends a serving. */
    public static boolean setFromKettle(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        var choice = target(player, pos);
        targets.remove(player);
        if (choice == null) {
            var old = level.getBlockState(pos);
            if (filled(state) <= filled(old)) return level.setBlockAndUpdate(pos, state);
            int empty = first(count(state)) & ~mask(level, pos, old);
            if (empty == 0) return level.setBlockAndUpdate(pos, state);
            choice = new Target(pos, Integer.numberOfTrailingZeros(empty), level, level.getGameTime());
        }
        var previous = pouring.get();
        pouring.set(choice);
        try { return level.setBlockAndUpdate(pos, state); }
        finally {
            if (previous == null) pouring.remove(); else pouring.set(previous);
        }
    }

    public static void changed(LevelChunk chunk, BlockPos pos, BlockState oldState, BlockState state) {
        if (!(chunk.getLevel() instanceof ServerLevel level)) return;
        int oldSize = count(oldState), size = count(state);
        if (oldSize == 0 && size == 0) return;
        int oldFull = filled(oldState), full = filled(state);
        int occupied = mask(chunk, pos, oldState);
        if (oldFull > 0 && full > 0 && oldState.getBlock() != state.getBlock()) occupied = 0;
        var choice = pouring.get();
        int pouredSeat = -1;
        if (full > oldFull && choice != null && choice.level == level && choice.pos.equals(pos)
                && choice.seat < size) {
            pouredSeat = choice.seat;
            occupied |= 1 << pouredSeat;
        }
        else if (full > oldFull && size > oldSize && oldSize > 0) occupied |= 1 << (size - 1);
        occupied &= first(size);
        while (Integer.bitCount(occupied) > full) occupied ^= Integer.highestOneBit(occupied);
        while (Integer.bitCount(occupied) < Math.min(full, size)) occupied |= Integer.lowestOneBit(first(size) & ~occupied);
        String key = key(pos);
        if (occupied != first(full)) chunk.getData(SEATS).putByte(key, (byte)occupied);
        else if (chunk.hasData(SEATS)) chunk.getData(SEATS).remove(key);
        // The owning block change already marks this chunk dirty.
        for (var player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) send(player, pos, state, occupied, pouredSeat);
    }

    private static void watch(ChunkWatchEvent.Sent event) {
        var player = event.getPlayer();
        var chunk = event.getChunk();
        if (!player.connection.hasChannel(Seats.TYPE) || !chunk.hasData(SEATS)) return;
        for (var key : chunk.getData(SEATS).getAllKeys()) {
            BlockPos pos;
            try { pos = BlockPos.of(Long.parseLong(key)); } catch (NumberFormatException ignored) { continue; }
            if (pos.getX() >> 4 != chunk.getPos().x || pos.getZ() >> 4 != chunk.getPos().z) continue;
            var state = chunk.getBlockState(pos);
            if (filled(state) > 0) send(player, pos, state, mask(chunk, pos, state), -1);
        }
    }
    private static void send(ServerPlayer player, BlockPos pos, BlockState state, int occupied, int pouredSeat) {
        if (player.connection.hasChannel(Seats.TYPE)) PacketDistributor.sendToPlayer(player,
                new Seats(player.serverLevel().dimension().location(), pos.immutable(), Block.getId(state), occupied, pouredSeat));
    }
    private TableCupSeats() {}
}
