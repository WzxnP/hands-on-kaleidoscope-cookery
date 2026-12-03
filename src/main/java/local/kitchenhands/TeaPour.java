package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.TeapotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.serializer.TeapotRecipeSerializer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.joml.Vector3f;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import com.pockyl.diegesis.api.event.SceneEvent;

/** Tea kettle arrival and pouring adapted from Hands-On Let's Do 1.3.2, KettleBehavior and KitchenMotions.Pour. */
public final class TeaPour implements StationBehavior {
    private static final String VESSEL = "tea_vessel", LEAF = "tea_leaf";
    static final ResourceLocation LIQUID = ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, "textures/misc/tea_liquid.png");
    private static final float MOUTH_Y = 6.25f;
    private static TeaPour active;
    private StationView view;
    private TeapotBlockEntity kettle;
    private StoveKettle serving;
    private final KettleLiquid liquid=new KettleLiquid();
    private int lastBrewStatus;
    private boolean lidOff;
    private final TeaLidControl lidControl = new TeaLidControl();
    private float whistleTime;
    private float simmerVolume;
    private final PouringVessel vessel = new PouringVessel();
    private final Icon leaf = new Icon();
    private final Vector3f mouth = new Vector3f(), leafFrom = new Vector3f();
    private float leafStartSize;
    private float pourAge = -1, leafAge = -1, lid, flow;
    private float strength;
    private int lidDirection = 1;
    private ResourceLocation fluidId;

    static void addNodes(SceneDefinition.Builder scene) {
        StoveKettle.nodes(scene);
        TeaLidControl.nodes(scene);
        scene.node(NodeDefinition.builder(VESSEL).notPickable().build());
        scene.node(NodeDefinition.builder(LEAF).notPickable().build());
    }

    @Override public void onSceneReady(StationView view) {
        view.node(VESSEL).ifPresent(n -> { n.setPainter(vessel); n.setVisible(false); });
        view.node(LEAF).ifPresent(n -> { n.setPainter(leaf); n.setVisible(false); });
    }

    @Override public void onOpen(StationView view) {
        this.view = view;
        kettle = view.level().getBlockEntity(view.pos()) instanceof TeapotBlockEntity tea ? tea : null;
        serving = kettle == null ? null : new StoveKettle(view,kettle);
        lastBrewStatus = kettle == null ? 0 : kettle.getStatus();
        lidOff = false;
        lidControl.reset();
        if (kettle != null) locateMouth();
        whistleTime = 0;
        simmerVolume = 0;
        active = this;
    }

    @Override public void onClose(StationView view) {
        view.loopSound("kitchenhands.ready", KettleSounds.WHISTLE, 0, 1);
        view.loopSound("kitchenhands.simmer", KettleSounds.SIMMER, 0, 1.35f);
        if (active == this) active = null;
        serving = null;
        lidOff = false;
        lidControl.reset();
        pourAge = leafAge = -1;
        lid = 0;
        vessel.stack = leaf.stack = ItemStack.EMPTY;
        view.node(VESSEL).ifPresent(n -> n.setVisible(false));
        view.node(LEAF).ifPresent(n -> n.setVisible(false));
        this.view = null;
        kettle = null;
    }

    // Cookery's block returns CONSUME for a rejected ingredient too, so check the native tank/slot transition.
    static boolean use(StationView view, Vector3f point, ItemStack held, boolean alternate, BooleanSupplier nativeUse) {
        var tea = active;
        if (tea == null || tea.view != view || tea.kettle == null) return nativeUse.getAsBoolean();
        // Already-served cups can still be moving even after the native kettle has become empty.
        if (tea.serving != null && tea.serving.busy() && !held.is(com.github.ysbbbbbb.kaleidoscopecookery.init.ModItems.EMPTY_CUP.get())) return false;
        if (held.isEmpty()) return tea.lidControl.surface(view, point, alternate, nativeUse);
        if (held.is(com.github.ysbbbbbb.kaleidoscopecookery.init.ModItems.EMPTY_CUP.get())) {
            if (tea.serving != null && KettleService.available()) {
                var eye = com.pockyl.diegesis.impl.client.focus.Projector.camera();
                var ray = view.toWorld(point.x,point.y,point.z).subtract(eye).normalize();
                if (!tea.serving.pointed(eye,ray)) return false;
                tea.serving.request(alternate);
                return true;
            }
            Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.translatable("kitchenhands.tea.place_cups"), true);
            return false;
        }
        var be = tea.kettle;
        // The lid, handle and mouth overlap in projection. Only a ray through the actual open rim can add contents.
        var eye = com.pockyl.diegesis.impl.client.focus.Projector.camera();
        var ray = view.toWorld(point.x,point.y,point.z).subtract(eye).normalize();
        var center = Vec3.atBottomCenterOf(view.pos()).add(0,MOUTH_Y/16,0);
        if (ray.y >= -.0001) return false;
        var at = eye.add(ray.scale((center.y-eye.y)/ray.y));
        if (Math.abs(at.x-center.x)>3.0/16 || Math.abs(at.z-center.z)>3.0/16) return false;
        if (!tea.lidOff || tea.lid < .94f) {
            Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.translatable("kitchenhands.tea.open_lid"),true);
            return false;
        }
        var before = be.getTeaFluidId();
        boolean slotEmpty = be.getInput().isEmpty();
        var source = held.copyWithCount(1);
        boolean used = nativeUse.getAsBoolean();
        if (used && before.equals(TeapotRecipeSerializer.EMPTY_TEA_FLUID) && !before.equals(be.getTeaFluidId())) {
            tea.beginPour(point, source);
            return true;
        }
        if (used && slotEmpty && ItemStack.isSameItemSameComponents(source, be.getInput())) {
            tea.beginLeaf(point, source);
            return true;
        }
        return false;
    }

    public static float lidOpening(TeapotBlockEntity kettle) {
        return active != null && active.kettle == kettle && active.view.isFocused() ? active.lid : 0;
    }
    public static int lidDirection(TeapotBlockEntity kettle) {
        return active != null && active.kettle == kettle ? active.lidDirection : 1;
    }

    static boolean waitForLid(TeapotBlockEntity be) {
        var tea = active;
        if (tea == null || tea.kettle != be) return false;
        tea.lidOff = false;
        return tea.lid > 0.02f;
    }

    static TeaLidControl controls(StationView v) {
        return active != null && active.view == v ? active.lidControl : null;
    }

    static boolean toggleLid(StationView v) {
        var t = active;
        if (t == null || t.view != v || t.kettle == null || t.serving != null && t.serving.busy()) return false;
        if (t.leafAge >= 0 || t.pourAge >= 0 && t.pourAge < 0.6f + t.flow) return true;
        t.lidOff = !t.lidOff;
        v.playSound(net.minecraft.sounds.SoundEvents.LANTERN_HIT, "tea_lid", 0.35f, t.lidOff ? 1.5f : 1.3f);
        return true;
    }

    public static void locateLid(TeapotBlockEntity be, com.github.ysbbbbbb.kaleidoscopecookery.client.model.TeapotModel model) {
        if (active != null && active.kettle == be && active.view.isFocused()) active.lidControl.capture(active.view, be, model);
    }

    public static void served(BlockPos pos, ItemStack serving, int count) {
        var tea = active;
        if (tea != null && tea.serving != null && tea.view.isFocused() && tea.view.pos().equals(pos))
            tea.serving.confirm(serving,count);
    }

    public static StoveKettle atStove(TeapotBlockEntity kettle) {
        return active != null && active.kettle == kettle && active.view.isFocused() ? active.serving : null;
    }
    static StoveKettle focusedStove() { return active != null && active.view.isFocused() ? active.serving : null; }
    public static boolean closeUpSteam(double x, double y, double z) {
        if (active==null || active.kettle==null || !active.view.isFocused()) return false;
        var p=active.view.pos();
        return Math.abs(x-p.getX()-0.5)<0.60 && Math.abs(z-p.getZ()-0.5)<0.60 && y-p.getY()>0.35 && y-p.getY()<1.4;
    }

    @Override public void onEvent(StationView view, SceneEvent event) {
        if (serving != null && event instanceof SceneEvent.Click click && StoveKettle.target(click.node()) && click.button() <= 1)
            serving.request(click.button()==1);
    }

    @Override public void tick(StationView view) {
        // Picking up the brewed kettle removes its block from the world.
        if (active == this && kettle != null && view.level().getBlockEntity(view.pos()) != kettle) {
            onClose(view);
            var mc = Minecraft.getInstance();
            if (mc.screen != null && DiegesisClient.isStationScreen(mc.screen) && view.isFocused()) mc.screen.onClose();
        }
    }

    private void locateMouth() {
        // Native model's bail runs across X. Pour on the open side, opposite the displaced lid.
        Direction forward = kettle.getBlockState().getValue(TeapotBlock.FACING);
        Direction x = view.facing().getClockWise(), z = view.facing().getOpposite();
        lidDirection = z == forward ? -1 : 1;
        if (lidDirection < 0) forward = forward.getOpposite();
        mouth.set(8 + 0.75f * (x.getStepX()*forward.getStepX() + x.getStepZ()*forward.getStepZ()), MOUTH_Y,
                8 + 0.75f * (z.getStepX()*forward.getStepX() + z.getStepZ()*forward.getStepZ()));
    }

    private void beginPour(Vector3f point, ItemStack source) {
        var cap = source.copy().getCapability(Capabilities.FluidHandler.ITEM);
        if (cap == null) return;
        var fluid = cap.drain(1000, IFluidHandler.FluidAction.EXECUTE);
        if (fluid.isEmpty()) return;
        lidOff = true;
        fluidId = kettle.getTeaFluidId();
        locateMouth();
        var approach = lidControl.pourLane(view,mouth);
        vessel.start(view,point,mouth,source,cap.getContainer(),KitchenBar.dropPreview(view),approach,false,false);
        flow = vessel.flow;
        pourAge = 0;
    }

    private void beginLeaf(Vector3f point, ItemStack source) {
        lidOff = true;
        locateMouth();
        leaf.stack = source;
        var preview = KitchenBar.dropPreview(view);
        if (preview == null) leafFrom.set(point.x, 11.5f, point.z - 2.5f);
        else leafFrom.set(preview.origin());
        leafStartSize = preview == null ? 3 : preview.size()*1.08f;
        leafAge = 0;
    }

    @Override public void frame(StationView view, float dt) {
        if (active != this || this.view != view || kettle == null || !view.isFocused()) return;
        dt = Mth.clamp(dt, 0, 0.1f);
        int status = kettle.getStatus();
        if (lastBrewStatus == 1 && status == 2 && lid < 0.25f) whistleTime = 0.85f;
        lastBrewStatus = status;
        if (whistleTime > 0) {
            whistleTime = lid >= 0.25f ? 0 : Math.max(0, whistleTime - dt);
            float envelope = Math.min(1, Math.min((0.85f - whistleTime) * 7, whistleTime * 5));
            view.loopSound("kitchenhands.ready", KettleSounds.WHISTLE, 0.12f * envelope, 1);
        }
        if (serving != null) serving.frame(dt);
        boolean overHeat = kettle.hasHeatSource(view.level())
                && !kettle.getTeaFluidId().equals(TeapotRecipeSerializer.EMPTY_TEA_FLUID)
                && (serving == null || !serving.busy());
        float volume = overHeat ? (status == 0 ? 0.09f : 0.20f) : 0;
        simmerVolume = Mth.approach(simmerVolume, volume, dt * 0.30f);
        view.loopSound("kitchenhands.simmer", KettleSounds.SIMMER, simmerVolume, 1.35f);
        strength = 0;
        if (pourAge >= 0) {
            var n = view.node(VESSEL).orElse(null);
            if (n != null) {
                if (!fluidId.equals(kettle.getTeaFluidId()) || !vessel.frame(n, pourAge += dt)) {
                    pourAge = -1;
                    n.setVisible(false);
                }
            }
        }
        if (pourAge >= 0) strength = vessel.strength;
        if (leafAge >= 0) {
            var n = view.node(LEAF).orElse(null);
            if (n != null) {
                if (kettle.getStatus() == 0 && !ItemStack.isSameItemSameComponents(leaf.stack, kettle.getInput())) {
                    leafAge = -1;
                    n.setVisible(false);
                } else if (pourAge < 0 || pourAge >= 0.5f + flow) {
                    float k = Mth.clamp((leafAge += dt) / 0.4f, 0, 1);
                    n.setVisible(k < 1);
                    n.moveTo(Mth.lerp(smooth(k), leafFrom.x, mouth.x), Mth.lerp(k, leafFrom.y, liquid.surface())
                            + 3.5f * Mth.sin(k * Mth.PI), Mth.lerp(smooth(k), leafFrom.z, mouth.z), 0);
                    n.rotateTo(17, -25, -35 * k, 0);
                    n.scaleTo(Mth.lerp(smooth(k),leafStartSize,3) * (1 - smooth((k - 0.78f) / 0.22f)), 0);
                    if (k >= 1) {
                        leafAge = -1;
                        liquid.strike(view.toWorld(mouth.x,0,mouth.z).subtract(Vec3.atLowerCornerOf(view.pos())),0.85f);
                    }
                }
            }
        }
        liquid.update(kettle,dt,pourAge,flow,strength,view.toWorld(mouth.x,0,mouth.z).subtract(Vec3.atLowerCornerOf(view.pos())));
        float target = lidOff || leafAge >= 0 || pourAge >= 0 && pourAge < 0.6f + flow ? 1 : 0;
        lid = Mth.clamp(lid + Math.signum(target - lid) * Math.min(Math.abs(target - lid), dt / 0.4f), 0, 1);
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public static void drawLiquid(TeapotBlockEntity kettle, PoseStack poses, MultiBufferSource buffers, int light) {
        var tea=active;
        if (tea==null || tea.kettle!=kettle || tea.lid<0.001f || !tea.view.isFocused()) return;
        var origin=Vec3.atLowerCornerOf(kettle.getBlockPos());
        Vec3 from=tea.view.toWorld(tea.vessel.spout.x,tea.vessel.spout.y,tea.vessel.spout.z).subtract(origin);
        Vec3 hit=tea.view.toWorld(tea.mouth.x,0,tea.mouth.z).subtract(origin);
        float rise=tea.serving==null ? 0 : tea.serving.bodyRise();
        poses.pushPose();
        poses.translate(0,rise,0);
        tea.liquid.draw(kettle,poses,buffers,light,from.subtract(0,rise,0),hit,tea.pourAge,tea.flow,tea.strength,tea.leafAge<0);
        poses.popPose();
    }

    static void drawStream(VertexConsumer out, PoseStack.Pose pose, Vec3 a, Vec3 b, float radius, float head, int fillColor, int light) {
        Vec3 last = a;
        for (int step = 1; step <= 6; step++) {
            float t = step * head / 6;
            Vec3 now = new Vec3(Mth.lerp(t,a.x,b.x), Mth.lerp(t*t,a.y,b.y), Mth.lerp(t,a.z,b.z));
            for (int face=0; face<4; face++) {
                float x1 = (face==0 || face==3) ? -radius : radius;
                float z1 = face<2 ? -radius : radius;
                float x2 = face<2 ? radius : -radius;
                float z2 = (face==1 || face==2) ? radius : -radius;
                int faceColor = net.minecraft.util.FastColor.ARGB32.lerp(face==0 ? 0.22f : face==1 ? 0.08f : 0, fillColor, 0xffffffff);
                vertex(out,pose,(float)last.x+x1,(float)last.y,(float)last.z+z1,faceColor,light);
                vertex(out,pose,(float)last.x+x2,(float)last.y,(float)last.z+z2,faceColor,light);
                vertex(out,pose,(float)now.x+x2,(float)now.y,(float)now.z+z2,faceColor,light);
                vertex(out,pose,(float)now.x+x1,(float)now.y,(float)now.z+z1,faceColor,light);
            }
            last=now;
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int color, int light) {
        out.addVertex(pose, x, y, z).setColor(color).setUv(0.5f, 0.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
    }

    private static final class Icon implements NodePainter {
        ItemStack stack = ItemStack.EMPTY;
        @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
            var mc = Minecraft.getInstance();
            if (!stack.isEmpty()) mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light,
                    OverlayTexture.NO_OVERLAY, poses, buffers, mc.level, 0);
        }
    }
}
