package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.init.tag.TagMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import com.pockyl.diegesis.impl.client.anim.Easing;
import com.pockyl.diegesis.impl.client.focus.Projector;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Hands-On Delight's SkilletBehavior.stroked and tossed, fitted to Cookery's wooden handle and fixed stove. */
final class WokHandle implements StationBehavior, NodePainter {
    private static final String HANDLE = "wok_handle";
    private static WokHandle active;
    private final StationView view;
    private float lastY;
    private double lastMove;
    private int heldSlot = -1;
    private int gripX, gripZ;
    private long lastFlick, pressedAt;
    private float strength, lastPrep, releasePrep;
    private double pressedTime, releasedTime = Double.NEGATIVE_INFINITY, lastLanding;
    private double tossedAt = Double.NEGATIVE_INFINITY;
    private BakedModel standModel, wetModel;
    private BakedQuad film;
    private List<BakedQuad> stand = List.of();

    WokHandle(StationView view) { this.view = view; }

    static void addNodes(SceneDefinition.Builder scene) {
        PanOil.register();
        // Cookery's north-facing handle spans x=7..9, y=1..3, z=-5..2. Move its centre when facing changes.
        scene.node(NodeDefinition.builder(HANDLE).at(8, 2, 8)
                .collider(new Box(new Vector3f(-1, -1, -3.5f), new Vector3f(1, 1, 3.5f))).strokes().build());
        scene.node(NodeDefinition.builder("wok_body").notPickable().build());
    }

    @Override public void onSceneReady(StationView v) {
        v.node("wok_body").ifPresent(node -> node.setPainter(this));
    }

    @Override public void onOpen(StationView v) {
        active = this;
        heldSlot = -1;
        tossedAt = Double.NEGATIVE_INFINITY;
        lastLanding = releasedTime = Double.NEGATIVE_INFINITY;
        align();
    }
    @Override public void onClose(StationView v) {
        if (active == this) active = null;
        heldSlot = -1;
    }
    @Override public void tick(StationView v) {
        if (active != this) return;
        var player = Minecraft.getInstance().player;
        if (heldSlot >= 0 && (player == null || player.getInventory().selected != heldSlot
                || shovelSlot(player) < 0)) release();
        align();
    }

    private void align() {
        var state = view.level().getBlockState(view.pos());
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return;
        var dir = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction xAxis = view.facing().getClockWise(), zAxis = view.facing().getOpposite();
        int x = dir.getStepX() * xAxis.getStepX() + dir.getStepZ() * xAxis.getStepZ();
        int z = dir.getStepX() * zAxis.getStepX() + dir.getStepZ() * zAxis.getStepZ();
        gripX = x;
        gripZ = z;
        view.node(HANDLE).ifPresent(n -> {
            n.moveTo(x * 9.5f, 0, z * 9.5f, 0);
            n.rotateTo(0, x == 0 ? 0 : 90, 0, 0);
        });
    }

    @Override public void onEvent(StationView v, SceneEvent event) {
        if (active != this || !(event instanceof SceneEvent.Stroke s) || !s.node().equals(HANDLE)
                || s.button() != 0 || s.phase() == SceneEvent.Stroke.Phase.HOVER) return;
        var mc = Minecraft.getInstance();
        if (mc.level != v.level() || mc.player == null || mc.gameMode == null) return;
        var player = mc.player;
        var at = s.point();
        if (s.phase() == SceneEvent.Stroke.Phase.START) {
            heldSlot = -1;
            if (shovelSlot(player) < 0) return;
            Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
            Vec3 tip = view.toWorld(at.x(), at.y(), at.z());
            var hit = mc.level.clip(new ClipContext(eye, tip, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(view.pos())) return;
            if (!WorkSurface.canStir(view) || time() < lastLanding) return;
            heldSlot = player.getInventory().selected;
            pressedAt = Util.getMillis();
            pressedTime = time();
            lastMove = pressedTime;
            lastY = at.y();
            return;
        }
        if (s.phase() == SceneEvent.Stroke.Phase.MOVE) sample(at.y());
        if (s.phase() == SceneEvent.Stroke.Phase.END && heldSlot >= 0) {
            if (Util.getMillis() - pressedAt < 350) flick(0.4f);
            release();
        }
    }

    static void cancelDrag() {
        if (active != null) active.release();
    }

    private void release() {
        if (heldSlot < 0) return;
        releasePrep = preparation();
        releasedTime = time();
        heldSlot = -1;
    }

    static boolean usesHandle(StationView view) {
        var h = active;
        return h != null && h.view == view && (h.heldSlot >= 0 || h.time() < h.lastLanding);
    }

    static void dragged(ScreenEvent.MouseDragged.Pre event) {
        var h = active;
        var mc = Minecraft.getInstance();
        if (h == null || h.heldSlot < 0 || event.getMouseButton() != 0 || mc.screen != event.getScreen()
                || !h.view.isFocused()) return;
        // Use the same vertical plane through the node as Diegesis.strokePoint, including mouse
        // samples between rendered frames. A quick lift and return still counts at its apex.
        var ray = Projector.rayAt(event.getMouseX(), event.getMouseY());
        var d = new Vec3(ray.direction().x, ray.direction().y, ray.direction().z);
        var look = mc.gameRenderer.getMainCamera().getLookVector();
        var anchor = h.view.toWorld(8 + 9.5f * h.gripX, 2, 8 + 9.5f * h.gripZ);
        Vec3 delta = anchor.subtract(ray.origin());
        double along = d.x * look.x() + d.z * look.z();
        if (Math.abs(along) < 1e-5) return;
        double distance = (delta.x * look.x() + delta.z * look.z()) / along;
        Vec3 point = ray.origin().add(d.scale(distance)).subtract(h.view.toWorld(8, 0, 8)).scale(16);
        h.sample((float)point.y);
    }

    private void sample(float y) {
        if (heldSlot < 0) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.gameMode == null || view.level() != mc.level) return;
        if (heldSlot != player.getInventory().selected || shovelSlot(player) < 0) {
            release();
            return;
        }
        double now = time();
        double dt = now - lastMove;
        if (dt <= 0) return;
        float speed = (float)((y - lastY) / dt);
        lastY = y;
        lastMove = now;
        if (speed > 30) flick(Mth.clamp((speed-30)/80,0,1));
    }

    private static int shovelSlot(net.minecraft.client.player.LocalPlayer player) {
        var inventory = player.getInventory();
        if (player.getMainHandItem().is(TagMod.KITCHEN_SHOVEL)) return inventory.selected;
        if (player.getMainHandItem().isEmpty() && player.containerMenu==player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty()) {
            for (int slot=0; slot<36; slot++)
                if (inventory.getItem(slot).is(TagMod.KITCHEN_SHOVEL)) return slot;
        }
        return -1;
    }

    private void flick(float power) {
        if (heldSlot >= 0) toss(power);
    }

    // Hands-On Delight's food collider accepts a bare-hand tap. Cookery runs the actual shovel use,
    // including ordinary durability and server-side cooking, with a shovel from this player's inventory.
    static boolean tapFood(StationView view) {
        var h=active;
        var mc=Minecraft.getInstance();
        if (h==null || h.view!=view || mc.player==null || !mc.player.getMainHandItem().isEmpty()
                || !WorkSurface.canStir(view)) return false;
        if (shovelSlot(mc.player)<0) return false;
        h.toss(.4f);
        return true;
    }

    private boolean toss(float power) {
        var mc=Minecraft.getInstance();
        long now=Util.getMillis();
        if (now-lastFlick < 420 || time() < lastLanding || !WorkSurface.canStir(view)
                || !(view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pot)
                || !pot.hasHeatSource(view.level()) || !pot.getBlockState().getValue(PotBlock.HAS_OIL)
                || mc.gameMode==null || mc.player==null || !mc.player.canInteractWithBlock(view.pos(),0)) return false;
        int tool=shovelSlot(mc.player);
        if (tool<0) return false;
        var inventory=mc.player.getInventory();
        var hit=new BlockHitResult(Vec3.atBottomCenterOf(view.pos()).add(0,0.25,0),Direction.UP,view.pos(),false);
        if (!NativeCookingUse.useFromSlot(mc.player,tool==inventory.selected ? -1 : tool,inventory.getItem(tool),
                () -> NativeCookingUse.use(mc.gameMode,mc.player,hit,false))) return false;
        lastPrep=preparation();
        heldSlot=-1;
        releasedTime=Double.NEGATIVE_INFINITY;
        lastFlick=now;
        strength=power;
        tossedAt=time();
        // Share a single release clock with the pan and every ingredient. Ordinary spatula strokes do not launch the pan.
        lastLanding=tossedAt+PanStirring.launch(view,power,tossedAt);
        view.playSound(net.minecraft.sounds.SoundEvents.LANTERN_STEP,HANDLE,0.35f,0.8f+0.2f*power);
        return true;
    }

    static double time() { return Util.getNanos()/1_000_000_000.0; }

    private float preparation() {
        if (heldSlot >= 0) return Easing.inOutCubic((float)((time()-pressedTime)/0.08));
        return releasePrep*(1-Easing.inOutCubic((float)((time()-releasedTime)/0.12)));
    }

    // The original pan, oil and food share the same parent from pickup through landing.
    private void body(PoseStack poses, Direction handle, float age) {
        float prep=preparation(), jerk=0;
        if (age>=0 && age<0.27f) {
            float up=Easing.inOutCubic(age/0.07f);
            jerk=up*(1-Easing.inOutCubic((age-0.07f)/0.20f));
            prep=lastPrep*(1-up);
        }
        float travel=0.9f*jerk+0.3f*prep;
        float tilt=11*(0.7f+0.3f*strength)*jerk;
        float lift=1.2f*jerk+0.5f*prep;
        poses.translate(0.5+handle.getStepX()*travel/16,lift/16,0.5+handle.getStepZ()*travel/16);
        poses.mulPose(switch(handle) {
            case SOUTH -> Axis.XP.rotationDegrees(tilt);
            case EAST -> Axis.ZN.rotationDegrees(tilt);
            case WEST -> Axis.ZP.rotationDegrees(tilt);
            default -> Axis.XN.rotationDegrees(tilt);
        });
        poses.translate(-0.5,0,-0.5);
    }

    static void moveFood(PotBlockEntity pot,PoseStack poses) {
        var h=active;
        if (h==null || !pot.getBlockPos().equals(h.view.pos()) || !h.view.isBlockHidden()) return;
        float age=(float)(time()-h.tossedAt);
        h.body(poses,pot.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING),age);
    }

    @Override public void paint(PoseStack poses, MultiBufferSource buffers, int light) {
        if (!view.isBlockHidden()) return;
        var state = view.level().getBlockState(view.pos());
        if (!state.hasProperty(PotBlock.HAS_BASE)) return;
        var blocks = Minecraft.getInstance().getBlockRenderer();
        poses.pushPose();
        poses.scale(16, 16, 16);
        poses.translate(0.5, 0, 0.5);
        poses.mulPose(Axis.YP.rotationDegrees((view.facing().get2DDataValue() * 90 + 180) % 360));
        poses.translate(-0.5, 0, -0.5);
        float t = (float)(time()-tossedAt);
        if ((t >= 0 && t < 0.27f) || preparation()>0) {
            if (state.getValue(PotBlock.HAS_BASE)) {
                var model = blocks.getBlockModel(state);
                if (standModel != model) {
                    stand = collectStand(state, model);
                    standModel = model;
                }
                var vertices = buffers.getBuffer(ItemBlockRenderTypes.getRenderType(state, false));
                for (var quad : stand) vertices.putBulkData(poses.last(), quad, 1, 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
                state = state.setValue(PotBlock.HAS_BASE, false);
            }
            body(poses, state.getValue(BlockStateProperties.HORIZONTAL_FACING), t);
        }
        float spread=PanStirring.oilSpread(view);
        if (state.getValue(PotBlock.SHOW_OIL)) {
            var wet=blocks.getBlockModel(state);
            if (wetModel!=wet) {
                wetModel=wet;
                film=null;
                for (var quad : wet.getQuads(state,null,RandomSource.create(42))) {
                    int[] data=quad.getVertices();
                    boolean oilFace=true;
                    for (int i=0;i<4;i++) oilFace &= Math.abs(Float.intBitsToFloat(data[i*(data.length/4)+1])-1.2f/16)<0.0001f;
                    if (oilFace) { film=quad; break; }
                }
            }
            if (film!=null) {
                var vertices=buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityTranslucent(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
                poses.pushPose();
                poses.translate(0.5,0,0.5);
                float radius=spread*(2-spread);
                poses.scale(radius,1,radius);
                poses.translate(-0.5,0,-0.5);
                vertices.putBulkData(poses.last(),film,1,1,1,0.46f,light,OverlayTexture.NO_OVERLAY);
                poses.popPose();
                state=state.setValue(PotBlock.SHOW_OIL,false);
            }
        }
        blocks.renderSingleBlock(state, poses, buffers, light, OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    private static List<BakedQuad> collectStand(BlockState state, BakedModel model) {
        var result = new ArrayList<BakedQuad>();
        var random = RandomSource.create(42);
        // Cookery bakes the supporting frame below the block origin; the pan itself starts at y=0.
        for (int face = 0; face <= 6; face++) {
            random.setSeed(42);
            for (var quad : model.getQuads(state, face == 6 ? null : Direction.from3DDataValue(face), random)) {
                int[] data = quad.getVertices();
                int stride = data.length / 4;
                boolean below = true;
                for (int i = 0; i < 4; i++) below &= Float.intBitsToFloat(data[i * stride + 1]) < 0;
                if (below) result.add(quad);
            }
        }
        return result;
    }
}
