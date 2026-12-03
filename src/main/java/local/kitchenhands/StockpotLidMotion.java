package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.StockpotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.init.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Adapts Hands-On Let's Do's LidRest rim hinge and PotBehavior's reversible 0.6 second lift. */
public final class StockpotLidMotion implements StationBehavior {
    private static StockpotLidMotion active;
    private final StationView view;
    private boolean closed, expectedClosed;
    private long expectedUntil;
    private float travel;
    private ItemStack movingLid = ItemStack.EMPTY;

    StockpotLidMotion(StationView view) { this.view = view; }

    @Override public void onOpen(StationView station) {
        active = this;
        settle();
    }

    @Override public void onClose(StationView station) {
        if (active == this) active = null;
        settle();
    }

    private void settle() {
        var state = view.level().getBlockState(view.pos());
        closed = state.hasProperty(StockpotBlock.HAS_LID) && state.getValue(StockpotBlock.HAS_LID);
        travel = closed ? 0 : 1;
        expectedUntil = 0;
        movingLid = ItemStack.EMPTY;
    }

    static void expect(LocalPlayer player, BlockPos pos) {
        var lid = active;
        if (lid == null || !lid.view.pos().equals(pos) || !lid.view.isFocused()
                || lid.view.level() != player.level()
                || !(player.level().getBlockEntity(pos) instanceof StockpotBlockEntity pot)) return;
        lid.expectedUntil = 0;
        var hand = player.getMainHandItem();
        boolean set = !pot.hasLid();
        if (set ? !hand.is(ModItems.STOCKPOT_LID.get()) : !hand.isEmpty()) return;
        // A full hand drops the real lid into the world. Only animate a lid transferred to/from the hand.
        ItemStack item = set ? hand : pot.getLidItem();
        lid.movingLid = item.isEmpty() ? ModItems.STOCKPOT_LID.get().getDefaultInstance() : item.copyWithCount(1);
        lid.expectedClosed = set;
        lid.expectedUntil = Util.getMillis() + 3000;
    }

    @Override public void frame(StationView station, float dt) {
        var state = station.level().getBlockState(station.pos());
        if (!state.hasProperty(StockpotBlock.HAS_LID)) return;
        boolean now = state.getValue(StockpotBlock.HAS_LID);
        if (now != closed) {
            closed = now;
            if (expectedUntil < Util.getMillis() || expectedClosed != now) {
                settle();
                return;
            }
            expectedUntil = 0;
        }
        if (closed && !movingLid.isEmpty() && StockpotContents.filling(station)) return;
        travel = Mth.clamp(travel + (closed ? -dt : dt) / 0.6f, 0, 1);
    }

    public static BlockState liquidView(StockpotBlockEntity pot, BlockState state) {
        var lid = active;
        if (lid != null && lid.view.level() == pot.getLevel() && lid.view.pos().equals(pot.getBlockPos())
                && lid.closed && lid.travel > 0 && !lid.movingLid.isEmpty() && state.hasProperty(StockpotBlock.HAS_LID))
            return state.setValue(StockpotBlock.HAS_LID, false);
        return state;
    }

    public static void render(StockpotBlockEntity pot, PoseStack poses, MultiBufferSource buffers, int light, int overlay) {
        var view = DiegesisClient.station(pot.getBlockPos()).orElse(null);
        if (view == null || view.level() != pot.getLevel() || !view.isBlockHidden()
                || !view.type().id().getNamespace().equals(KitchenHands.ID)
                || !view.type().id().getPath().equals(KitchenHands.Station.SOUP.path)) return;
        var state = pot.getBlockState();
        if (!state.hasProperty(StockpotBlock.HAS_LID)) return;
        var mc = Minecraft.getInstance();
        var lid = active;
        boolean moving = lid != null && lid.view == view && !lid.movingLid.isEmpty() && lid.travel > 0 && lid.travel < 1;
        BlockState body = moving ? state.setValue(StockpotBlock.HAS_LID, false) : liquidView(pot,state);
        mc.getBlockRenderer().renderSingleBlock(body, poses, buffers, light, overlay);
        if (!moving) return;
        lid.paintMovingLid(poses, buffers, light, overlay, state);
    }

    private void paintMovingLid(PoseStack poses, MultiBufferSource buffers, int light, int overlay, BlockState state) {
        float yaw = yaw(view.facing());
        poses.pushPose();
        poses.translate(0.5, 0, 0.5);
        poses.mulPose(Axis.YN.rotationDegrees(yaw));
        poses.translate(-0.5, 0, -0.5);
        poses.scale(1f / 16, 1f / 16, 1f / 16);
        float k = smooth(travel);
        float away = smooth((k - 0.1f) / 0.4f);
        float scale = 1 - smooth((k - 0.4f) / 0.6f);
        boolean constrained = state.getValue(StockpotBlock.HAS_CHAINS)
                || !view.level().getBlockState(view.pos().above()).getCollisionShape(view.level(), view.pos().above()).isEmpty();
        float swing = (constrained ? 18f : 72f) * smooth((k - 0.1f) / 0.65f);
        // The lid's near edge rests on the rim at z=2, y=7. Lift about that edge toward the hand.
        poses.translate(8, 7 + 0.8f * Mth.sin(Mth.PI * k), 2 - 0.7f * away);
        poses.mulPose(Axis.XN.rotationDegrees(swing));
        poses.scale(scale, scale, scale);
        poses.translate(0, 0, 6);
        poses.mulPose(Axis.YP.rotationDegrees(yaw - yaw(state.getValue(BlockStateProperties.HORIZONTAL_FACING))));
        poses.scale(16, 16, 16);
        poses.translate(0, 0.5, 0);
        Minecraft.getInstance().getItemRenderer().renderStatic(movingLid, ItemDisplayContext.NONE, light, overlay,
                poses, buffers, view.level(), 0);
        poses.popPose();
    }

    private static float yaw(Direction side) { return (side.get2DDataValue() * 90 + 180) % 360; }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
