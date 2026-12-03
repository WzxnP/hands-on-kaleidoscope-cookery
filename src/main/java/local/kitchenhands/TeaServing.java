package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.EmptyCupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeacupItem;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem;
import com.mojang.math.Axis;
import java.util.ArrayDeque;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** KettleBehavior's 55° lean and KettleCups' approach, tip, run, settle and return timing.
 * Cookery stores servings on the picked-up kettle and fills physically placed cups. */
public final class TeaServing {
    private record Order(ClientLevel level, BlockPos pos, int slot, ItemStack kettle, TeacupBlock cups,
                         int filled, int count, int previousMask, int seat) {}
    private static final ArrayDeque<Order> queued = new ArrayDeque<>();
    private static Order predicted, current;
    private static long started;
    private static boolean quick, pouringSound;
    private static Vec3 rim;
    private static int color;

    static void register() {
        NeoForge.EVENT_BUS.addListener(TeaServing::render);
        TableCupDisplay.register();
        NeoForge.EVENT_BUS.addListener(TeaServing::hand);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            predicted = current = null;
            queued.clear();
        });
    }

    public static boolean before(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        predicted = null;
        if (hand != InteractionHand.MAIN_HAND || player.isSecondaryUseActive() || player.isSpectator()
                || !(player.getMainHandItem().getItem() instanceof TeapotItem) || !KitchenView.enabled()) return false;
        var level = player.clientLevel;
        var pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof EmptyCupBlock || state.getBlock() instanceof TeacupBlock)) return false;
        var contents = TeapotItem.getPourOut(player.getMainHandItem(), level);
        int filled = state.getBlock() instanceof TeacupBlock tea ? state.getValue(tea.getTeaCountProperty()) : 0;
        // Cookery otherwise falls through to removing a filled cup when the kettle is empty, wrong or full.
        if (!(contents.getItem() instanceof TeacupItem drink) || !(drink.getBlock() instanceof TeacupBlock cups)
                || filled > 0 && (state.getBlock() != cups || filled >= state.getValue(cups.getCupCountProperty()))) {
            player.displayClientMessage(Component.translatable("kitchenhands.tea."
                    + (contents.isEmpty() ? "unready" : state.getBlock().asItem() != contents.getItem() ? "different" : "full")),true);
            return true;
        }
        var model = TableCupModel.of(state,cups);
        var origin = Vec3.atLowerCornerOf(pos);
        int seat = TableCupDisplay.pick(model,player.getEyePosition().subtract(origin),hit.getLocation().subtract(origin));
        int occupied = TableCupDisplay.mask(pos,state);
        if (seat < 0 || (occupied & (1 << seat)) != 0) {
            player.displayClientMessage(Component.translatable("kitchenhands.tea." + (seat < 0 ? "aim" : "seat_full")),true);
            return true;
        }
        TableCupSeats.aim(pos,seat);
        predicted = new Order(level, pos.immutable(), player.getInventory().selected,
                player.getMainHandItem().copyWithCount(1), cups, filled + 1, model.count(), occupied, seat);
        return false;
    }

    public static void after(InteractionResult result) {
        var order = predicted;
        predicted = null;
        if (order == null || !result.consumesAction() || !matches(order)) return;
        TableCupDisplay.predicted(order.pos,order.level.getBlockState(order.pos),order.previousMask | (1 << order.seat),order.seat);
        if (current == null || !usable(current)) {
            queued.clear();
            start(order,false);
        } else {
            queued.addLast(order);
        }
    }

    private static boolean matches(Order order) {
        BlockState state = order.level.getBlockState(order.pos);
        return state.is(order.cups) && state.getValue(order.cups.getTeaCountProperty()) >= order.filled
                && state.getValue(order.cups.getCupCountProperty()) == order.count;
    }

    private static boolean usable(Order order) {
        var mc = Minecraft.getInstance();
        return mc.level == order.level && mc.player != null && mc.screen == null && mc.options.getCameraType().isFirstPerson()
                && !mc.player.isSpectator() && mc.player.getInventory().selected == order.slot
                && mc.player.getMainHandItem().is(order.kettle.getItem()) && mc.player.canInteractWithBlock(order.pos,0)
                && matches(order) && (TableCupDisplay.mask(order.pos,order.level.getBlockState(order.pos)) & (1 << order.seat)) != 0
                && KitchenView.enabled();
    }

    private static void start(Order order, boolean fast) {
        current = order;
        quick = fast;
        pouringSound = false;
        started = Util.getMillis();
        var state = order.level.getBlockState(order.pos);
        String tea = BuiltInRegistries.BLOCK.getKey(order.cups).getPath();
        rim = surface(order,state,0);
        color = TeaCupLayout.color(tea);
    }

    private static Vec3 surface(Order order, BlockState state, float level) {
        return TableCupModel.of(state,order.cups).surface(order.seat,level).add(Vec3.atLowerCornerOf(order.pos));
    }

    static float fill(float progress) {
        return TableTeaLeaves.fillAt(progress);
    }

    static float fraction(BlockPos pos, int seat) {
        if (current != null && current.pos.equals(pos) && current.seat == seat) {
            float age = (Util.getMillis()-started)/1000f;
            return fill(quick ? (age-.26f)/.45f : (age-.42f)/.80f);
        }
        for (var order : queued) if (order.pos.equals(pos) && order.seat == seat) return 0;
        return 1;
    }

    private static void hand(RenderHandEvent event) {
        if (current != null && event.getHand() == InteractionHand.MAIN_HAND && usable(current)) event.setCanceled(true);
    }

    public static boolean nearPouringCup(double x, double y, double z) {
        var order=current;
        if (order==null) return false;
        double dy=y-order.pos.getY();
        return dy>=0 && dy<.85 && Math.abs(x-order.pos.getX()-.5)<.56 && Math.abs(z-order.pos.getZ()-.5)<.56;
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t*t*(3-2*t);
    }

    private static void render(RenderLevelStageEvent event) {
        if (current == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        float come = quick ? 0.16f : 0.26f, tip = quick ? 0.10f : 0.16f, run = quick ? 0.45f : 0.80f;
        float go = quick ? 0.20f : 0.30f;
        float age = (Util.getMillis() - started) / 1000f;
        float settleAt = come + tip + run, leave = settleAt + tip;
        if (age >= leave + go || !usable(current)) {
            current = null;
            while (!queued.isEmpty()) {
                var next = queued.removeFirst();
                if (usable(next)) { start(next,true); break; }
            }
            return;
        }
        var mc = Minecraft.getInstance();
        var state=current.level.getBlockState(current.pos);
        float progress = Mth.clamp((age-come-tip)/run,0,1);
        rim=surface(current,state,fill(progress));
        Vec3 opening=surface(current,state,1);
        Vec3 eye = event.getCamera().getPosition();
        var delta = opening.subtract(eye);
        var forward = new Vec3(delta.x,0,delta.z);
        if (forward.horizontalDistanceSqr() < 0.001) forward = Vec3.directionFromRotation(0, mc.player.getYRot());
        forward = forward.normalize();
        var right = new Vec3(-forward.z,0,forward.x).scale(mc.player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1);
        var towardCup = forward.scale(0.25).subtract(right).normalize();
        float yaw = (float)Math.atan2(-towardCup.z,towardCup.x);
        float held = age < come ? smooth(age/come) : 1 - smooth((age-leave)/go);
        float tilt = age < settleAt ? smooth((age-come)/tip) : 1-smooth((age-settleAt)/tip);
        float angle = -55*tilt + 10*Mth.sin(Mth.PI*held)*(1-tilt);
        Vec3 relativeRim = rim.subtract(eye);
        var clip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        // Scale the entire working pose around the cup if the camera is unusually close or level with its rim.
        // The stream and model keep the same lip, and the player's view stays under mouse control.
        float fit = visibleScale(clip,delta,towardCup,yaw);
        float scale = Mth.lerp(held,0.28f,0.60f * fit);
        // The spout of teapot_3d ends at model (16, 3.75, 8). The hollow side handle is at X=0.
        var lip = new Vec3(0.50,-4.25/16.0,0).scale(scale).zRot(-angle*Mth.DEG_TO_RAD).yRot(yaw);
        Vec3 working = opening.add(0,0.28*fit,0).subtract(towardCup.scale(0.045*fit)).subtract(lip);
        var home = eye.add(new Vec3(event.getCamera().getLookVector()).scale(0.45)).add(right.scale(0.32)).add(0,-0.28,0);
        Vec3 center = home.lerp(working,held).add(0,0.09*Math.sin(Math.PI*held),0);
        Vec3 local = center.subtract(eye);
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        int light = LevelRenderer.getLightColor(current.level,current.pos);
        poses.pushPose();
        poses.translate(local.x,local.y,local.z);
        poses.mulPose(Axis.YP.rotation(yaw));
        poses.mulPose(Axis.ZP.rotationDegrees(angle));
        poses.scale(scale,scale,scale);
        mc.getItemRenderer().renderStatic(current.kettle,ItemDisplayContext.NONE,light,OverlayTexture.NO_OVERLAY,poses,buffers,current.level,0);
        poses.popPose();
        if (age >= come + tip && age < settleAt) {
            float flow = Math.min(1,progress/0.08f) * Math.min(1,(1-progress)/0.20f);
            var out = buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
            TeaPour.drawStream(out,poses.last(),local.add(lip),relativeRim,0.019f*flow,smooth(progress/0.08f),color,light);
            TableTeaLeaves.stream(poses,buffers,light,local.add(lip),relativeRim,progress,current.cups,current.seat);
            if (!pouringSound && progress>=.08f) {
                KettleSounds.stream(current.level,rim,quick);
                pouringSound = true;
            }
        } else if (age>=settleAt && age<leave) {
            float t=(age-settleAt)/tip;
            var lastMouth=relativeRim.add(0,.28*fit,0).subtract(towardCup.scale(.045*fit));
            var drop=lastMouth.lerp(relativeRim,t*t);
            var out=buffers.getBuffer(RenderType.entityCutoutNoCull(TeaPour.LIQUID));
            TeaPour.drawStream(out,poses.last(),drop.add(0,.012*fit,0),drop,.008f*fit*(1-t),1,color,light);
        }
    }

    private static float visibleScale(Matrix4f clip, Vec3 target, Vec3 direction, float yaw) {
        var mouth = target.add(0,0.28,0).subtract(direction.scale(0.045));
        var shape = new Matrix4f().translation((float)mouth.x,(float)mouth.y,(float)mouth.z)
                .rotateY(yaw).rotateZ(-55*Mth.DEG_TO_RAD).scale(0.60f).translate(-0.50f,4.25f/16,0);
        var transform = new Matrix4f(clip).mul(shape);
        var corner = new Vector4f();
        var cup = new Vector4f((float)target.x,(float)target.y,(float)target.z,1).mul(clip);
        float fit = 1;
        for (int i=0;i<8;i++) {
            corner.set((i&1)==0 ? -0.5f : 0.5f, (i&2)==0 ? -0.5f : 0.22f, (i&4)==0 ? -0.32f : 0.32f, 1).mul(transform);
            fit = Math.min(fit, limit(cup.w-0.05f,corner.w-0.05f));
            fit = Math.min(fit, limit(0.94f*cup.w+cup.x,0.94f*corner.w+corner.x));
            fit = Math.min(fit, limit(0.94f*cup.w-cup.x,0.94f*corner.w-corner.x));
            fit = Math.min(fit, limit(0.90f*cup.w+cup.y,0.90f*corner.w+corner.y));
            fit = Math.min(fit, limit(0.90f*cup.w-cup.y,0.90f*corner.w-corner.y));
        }
        return Mth.clamp(fit,0.16f,1);
    }

    private static float limit(float rimDistance, float cornerDistance) {
        return cornerDistance >= 0 ? 1 : rimDistance <= 0 ? 0 : rimDistance/(rimDistance-cornerDistance);
    }
    private TeaServing() {}
}
