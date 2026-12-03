package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.MillstoneBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ShawarmaSpitBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StockpotBlock;
import com.pockyl.diegesis.api.Diegesis;
import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.*;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.api.station.StationType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class KitchenHands {
    static final String ID = "kitchenhands";
    static final String COOKERY = "kaleidoscope_cookery";

    public KitchenHands(IEventBus bus, ModContainer container) {
        KitchenView.register(bus, container);
        TeaServing.register();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.HIGH, ScreenEvent.MouseButtonPressed.Pre.class, KitchenBar::pressed);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST, ScreenEvent.MouseButtonPressed.Pre.class, StationPicking::press);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST, ScreenEvent.MouseButtonPressed.Pre.class, WorkSurface::boardPress);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST, ScreenEvent.MouseButtonPressed.Pre.class, TeaLidControl::press);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST, ScreenEvent.MouseDragged.Pre.class, WorkSurface::dragged);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(KitchenBar::released);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(StationBook::recipesChanged);
        bus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> {
            for (Station station : Station.values()) register(station);
        }));
    }

    enum Station {
        POT("pot", 4, 6, 29, 27), BOARD("chopping_board", 2, 7, 29, 27),
        SOUP("stockpot", 7, 7, 29, 27), TEA("teapot", 8, 5, 26, 22),
        STEAM("steamer", 8, 7, 31, 25), TRAY("bamboo_tray", 2, 8, 29, 28),
        SPIT("shawarma_spit", 14, 6, 58, 24), MILL("millstone", 15, 10, 118, 53);

        final String path;
        final int height, radius, cameraBack, cameraRise;
        private CameraRig shot;

        Station(String path, int height, int radius, int cameraBack, int cameraRise) {
            this.path = path;
            this.height = height;
            this.radius = radius;
            this.cameraBack = cameraBack;
            this.cameraRise = cameraRise;
        }

        private float surfaceHeight(BlockState state) {
            if (this == STEAM && state.hasProperty(SteamerBlock.HALF)) {
                return state.getValue(SteamerBlock.HALF) ? 8 : 16;
            }
            if (this == SOUP && state.hasProperty(StockpotBlock.HAS_LID)) {
                return state.getValue(StockpotBlock.HAS_LID) ? 9 : 7;
            }
            // Both halves are real block entities with separate inventories.
            if (this == SPIT && state.hasProperty(ShawarmaSpitBlock.HALF)) {
                return state.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER ? 8 : 14;
            }
            return height;
        }

        float surfaceHeight(StationView view) {
            return surfaceHeight(view.level().getBlockState(view.pos()));
        }

        private float defaultAim() {
            return this == MILL ? 9.5f : this == SPIT ? 14.4f : height;
        }

        private float aim(BlockState state) {
            if (this == SOUP) return height;
            if (this == MILL) return defaultAim();
            // Frame the same whole two-block tower from either independently usable half.
            if (this == SPIT && state.hasProperty(ShawarmaSpitBlock.HALF)) {
                return state.getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER ? defaultAim() - 16 : defaultAim();
            }
            return surfaceHeight(state);
        }

        boolean contains(StationView view, Vector3f p) {
            if (p == null) return false;
            float rx = radius, rz = radius;
            if (this == BOARD) {
                var state = view.level().getBlockState(view.pos());
                if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return false;
                boolean parallel = view.facing().getAxis() == state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis();
                rx = parallel ? 7 : 6;
                rz = parallel ? 6 : 7;
            }
            return Math.abs(p.x - 8) <= rx && Math.abs(p.z - 8) <= rz;
        }

        private boolean canOpen(Player player, BlockPos pos, BlockState state) {
            if (!KitchenView.enabled() || player.isShiftKeyDown()) return false;
            var center=Vec3.atBottomCenterOf(pos);
            Direction towardPlayer=Direction.getNearest(player.getX()-center.x,0,player.getZ()-center.z);
            if (!towardPlayer.getAxis().isHorizontal()) towardPlayer=player.getDirection().getOpposite();
            Direction facing=orientation().resolve(state,towardPlayer);
            var rig=camera();
            float lift=cameraLift(state);
            float side = cameraSide();
            Vec3 eye=toLevel(center,facing,new Vector3f(rig.position()).add(side,0,0),lift);
            Vec3 target=toLevel(center,facing,rig.target(),lift);
            var level = player.level();
            if (solidAt(level, player, eye)) return false;
            var entry = level.clip(new ClipContext(player.getEyePosition(), eye,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            return entry.getType() == HitResult.Type.MISS && visible(level, player, eye, target, pos);
        }

        private static Vec3 toLevel(Vec3 center, Direction facing, Vector3fc point, float lift) {
            var xAxis=facing.getClockWise();
            var zAxis=facing.getOpposite();
            double x=(point.x()-8)/16.0, z=(point.z()-8)/16.0;
            return center.add(x*xAxis.getStepX()+z*zAxis.getStepX(),(point.y()+lift)/16.0,
                    x*xAxis.getStepZ()+z*zAxis.getStepZ());
        }

        private StationType.Orientation orientation() {
            return this==POT ? StationType.Orientation.BLOCK : StationType.Orientation.PLAYER;
        }

        private int workPlane() {
            return switch(this) {
                case BOARD -> 3; case SOUP -> 10; case STEAM -> 16; default -> height;
            };
        }

        private float cameraLift(BlockState state) {
            // SteamerBehavior lifts the complete shot with the open rack. Cookery racks are 8px tall.
            if (this==STEAM) return surfaceHeight(state)-workPlane();
            return aim(state)-defaultAim();
        }

        private float cameraSide() {
            return this == MILL ? 20 : this == SPIT ? 9 : 0;
        }

        private void frameCamera(StationView view) {
            float side=cameraSide(), lift=cameraLift(view.level().getBlockState(view.pos()));
            if (side == 0 || DiegesisClient.arrival() < .98f) {
                view.moveCamera(side,lift,0);
                return;
            }
            // Keep the workspace to the right of the book even when the camera encircles it.
            // moveCamera translates the eye and aim together, preserving the projection used for input.
            var look=Minecraft.getInstance().gameRenderer.getMainCamera().getLookVector();
            var across=view.facing().getClockWise();
            var into=view.facing().getOpposite();
            float horizontal=(float)Math.hypot(look.x(),look.z());
            if (horizontal < .001f) return;
            float x=(look.x()*into.getStepX()+look.z()*into.getStepZ())*side/horizontal;
            float z=-(look.x()*across.getStepX()+look.z()*across.getStepZ())*side/horizontal;
            view.moveCamera(x,lift,z);
        }

        private boolean visible(Level level, Player player, Vec3 eye, Vec3 target, BlockPos pos) {
            var hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.MISS || pos.equals(hit.getBlockPos())) return true;
            var hitPos = hit.getBlockPos();
            var part = level.getBlockState(hitPos);
            if (!part.is(level.getBlockState(pos).getBlock())) return false;
            if (this == SPIT) {
                boolean upper = level.getBlockState(pos).getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER;
                return (upper ? pos.below() : pos.above()).equals(hitPos)
                        && part.getValue(ShawarmaSpitBlock.HALF) != level.getBlockState(pos).getValue(ShawarmaSpitBlock.HALF);
            }
            if (this == MILL) {
                var index = part.getValue(MillstoneBlock.PART);
                return hitPos.offset(-index.getPosX(), 0, -index.getPosY()).equals(pos);
            }
            return false;
        }

        private static boolean solidAt(Level level, Player player, Vec3 eye) {
            return level.getBlockCollisions(player, new AABB(eye, eye).inflate(0.12)).iterator().hasNext();
        }

        private CameraRig camera() {
            if (shot==null) shot=switch(this) {
                case BOARD -> originalShot(7.5f,35.5f,-21,7.5f,1,8,30);
                case SOUP -> originalShot(8,41,-21,8,6.5f,8,30);
                case TEA -> originalShot(-16.52f,31.09f,-20.52f,8,4,4,30);
                // Cookery's handle points to local north. Rotate the source skillet shot and its aim
                // by a half turn around the block centre so the camera still looks along the handle.
                case POT -> originalShot(8,40,-34,8,1,2,34);
                case STEAM -> originalShot(8,52.17f,-25.35f,8,12.5f,8,30);
                default -> cookeryShot();
            };
            return shot;
        }

        private static CameraRig originalShot(float x,float y,float z,float aimX,float aimY,float aimZ,float fov) {
            return new CameraRig(new Vector3f(x,y,z),new Vector3f(aimX,aimY,aimZ),fov,
                    CameraRig.DEFAULT.transition(),Optional.empty(),List.of(),Map.of());
        }

        private CameraRig cookeryShot() {
            if (this == MILL || this == SPIT) {
                boolean mill=this == MILL;
                // The mill turns a 46-pixel beam and leads a donkey around a two-block radius.
                // The spit has independent food rings at 14 and 24 pixels and a cap at 32.
                var orbit=new CameraOrbit(Optional.empty(),new float[]{-180,180},
                        mill ? new float[]{16,32} : new float[]{13,28},
                        new float[]{.96f,1.18f},135,.075f,11);
                return new CameraRig(new Vector3f(8,defaultAim()+cameraRise,8-cameraBack),
                        new Vector3f(8,defaultAim(),8),mill ? 49 : 47,.36f,Optional.empty(),List.of(),Map.of())
                        .withKeepWidth(mill ? 1.68f : 1.32f).withOrbit(orbit);
            }
            var orbit = new CameraOrbit(Optional.empty(), new float[] {-50, 50}, new float[] {25, 67},
                    new float[] {0.85f, 1.2f}, 160, 0.1f, 14);
            return new CameraRig(new Vector3f(8, defaultAim() + cameraRise, 8 - cameraBack), new Vector3f(8, defaultAim(), 8),
                    45, 0.28f, Optional.empty(), List.of(), Map.of()).withOrbit(orbit);
        }
    }

    private static void register(Station s) {
        var id = ResourceLocation.fromNamespaceAndPath(ID, s.path);
        var target = ResourceLocation.fromNamespaceAndPath(COOKERY, s.path);
        var block = BuiltInRegistries.BLOCK.getOptional(target).orElseThrow();
        var type = Diegesis.station(id).blocks(block).clientOnly()
                .orientation(s.orientation())
                .when(state -> KitchenView.enabled() && !WorkSurface.usingBlock())
                .openWhen(s::canOpen);
        if (s == Station.SOUP || s == Station.POT) type.hidesBlock();
        if (s == Station.MILL) {
            type.anchor((level, pos, state) -> {
                var part = state.getValue(MillstoneBlock.PART);
                return pos.offset(-part.getPosX(), 0, -part.getPosY());
            });
        }
        Diegesis.register(type.build());
        var scene = SceneDefinition.builder().idleVisible(false).workPlane(s.workPlane())
                .camera(s.camera()).clearView(ClearViewOptions.OFF)
                .inventoryDrawer(KitchenBar.drawer())
                .ui(InterfaceOptions.builder().inventoryPanel(false).hidePlayer(true).build());
        if (s == Station.BOARD) {
            scene.node(NodeDefinition.builder("cut_mark").at(8, 2, 8).notPickable().build());
            BoardAssembly.nodes(scene);
        }
        if (s == Station.TEA) TeaPour.addNodes(scene);
        if (s == Station.SOUP) {
            // The physical dish and lid already travel to the hand when Cookery transfers them.
            scene.gains(GainOptions.OFF).node(NodeDefinition.builder(StockpotServing.NODE).notPickable().build())
                    .node(NodeDefinition.builder(StockpotContents.VESSEL).notPickable().build());
        }
        if (StationPicking.handles(s)) {
            StationPicking.addNodes(scene, s);
        } else {
            scene.node(NodeDefinition.builder("surface").at(8, s.height, 8)
                    .collider(new Box(new Vector3f(-s.radius, -0.25f, -s.radius),
                            new Vector3f(s.radius, 0.25f, s.radius))).strokes().build());
        }
        scene
                .node(RecipeBookMount.definition())
                .node(NodeDefinition.builder("utensil").notPickable().build());
        if (s == Station.POT) {
            WokHandle.addNodes(scene);
            WokOilPour.nodes(scene);
        }
        DiegesisClient.registerScene(id, scene.build());
        DiegesisClient.registerBehavior(id, view -> new WorkSurface(s));
        if (s == Station.BOARD) DiegesisClient.addBehavior(id, view -> new BoardAssembly());
        if (s == Station.POT) {
            DiegesisClient.addBehavior(id, WokHandle::new);
            DiegesisClient.addBehavior(id, WokOilPour::new);
        }
        if (s == Station.TEA) DiegesisClient.addBehavior(id, view -> new TeaPour());
        if (s == Station.SOUP) DiegesisClient.addBehavior(id, StockpotLidMotion::new);
        if (s == Station.SOUP) DiegesisClient.addBehavior(id, StockpotServing::new);
        if (s == Station.SOUP) DiegesisClient.addBehavior(id, StockpotContents::new);
        DiegesisClient.addBehavior(id, view -> new StationBehavior() {
            private void align(StationView active) {
                float delta = s.surfaceHeight(active) - s.height;
                if (s == Station.SPIT) StationPicking.alignSpit(active, active.level().getBlockState(active.pos()));
                active.node("surface").ifPresent(node -> node.moveTo(0, delta, 0, 0));
                s.frameCamera(active);
            }
            @Override public void onEvent(StationView active, SceneEvent event) {
                if (StationPicking.handles(s)) StationPicking.stroke(s, active, event);
            }
            @Override public void onOpen(StationView active) {
                align(active);
                if (s == Station.POT) PanStirring.open(active);
            }
            @Override public void onClose(StationView active) {
                if (s == Station.POT) PanStirring.close(active);
            }
            @Override public void tick(StationView active) {
                if (!active.isFocused()) return;
                align(active);
                var mc = Minecraft.getInstance();
                if (mc.player == null || mc.screen == null || !DiegesisClient.isStationScreen(mc.screen)
                        || DiegesisClient.arrival() < 0.99f) return;
                Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
                Vec3 target = active.toWorld(8, s.aim(active.level().getBlockState(active.pos())), 8);
                if (Station.solidAt(active.level(), mc.player, eye)
                        || !s.visible(active.level(), mc.player, eye, target, active.pos())) {
                    mc.screen.onClose();
                }
            }
        });
        DiegesisClient.addBehavior(id, view -> new RecipeBookMount(s));
        DiegesisClient.addBook(id, view -> new StationBook(s), StationBook.STYLE);
    }
}
