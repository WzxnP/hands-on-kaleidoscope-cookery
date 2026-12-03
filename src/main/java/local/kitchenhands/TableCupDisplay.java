package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.EmptyCupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.drink.TeacupBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeacupItem;
import com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem;
import com.github.ysbbbbbb.kaleidoscopecookery.init.registry.TeacupRegistry;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Native cups have two counts, but no separate renderable vessel or water plane per place. */
public final class TableCupDisplay {
    // Chunk mesh workers only announce positions. All level reads and per-cup state live on the client thread.
    private static final Set<BlockPos> visible = ConcurrentHashMap.newKeySet();
    private static final Map<BlockPos, Group> groups = new HashMap<>();
    private static final Map<TableCupModel,Map<VoxelShape,VoxelShape>> outlines = new WeakHashMap<>();
    private record Brew(CustomData data, TeacupBlock tea) {}
    private static final Map<ItemStack,Brew> recipes = new WeakHashMap<>();
    private static final class Group {
        BlockState state, receipt;
        TeacupBlock style;
        int mask, receiptMask;
        final BlockState[] localPour = new BlockState[4];
        final long[] observerStart = new long[4];
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(TableCupDisplay::render);
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            if (!(event.getLevel() instanceof ClientLevel)) return;
            var chunk = event.getChunk().getPos();
            visible.removeIf(pos -> (pos.getX() >> 4) == chunk.x && (pos.getZ() >> 4) == chunk.z);
            groups.keySet().removeIf(pos -> (pos.getX() >> 4) == chunk.x && (pos.getZ() >> 4) == chunk.z);
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ClientLevel) {
                visible.clear();
                groups.clear();
                outlines.clear();
                recipes.clear();
            }
        });
    }

    public static boolean isTable(BlockState state) {
        return state.getBlock() instanceof EmptyCupBlock || state.getBlock() instanceof TeacupBlock;
    }

    public static void observe(BlockPos pos) {
        visible.add(pos.immutable());
    }

    public static void changed(BlockPos pos, BlockState oldState, BlockState state) {
        if (isTable(state)) observe(pos);
        else if (isTable(oldState)) {
            visible.remove(pos);
            groups.remove(pos);
        }
    }

    static TeacupBlock heldTea() {
        var mc = Minecraft.getInstance();
        return mc.player==null ? null : styleOf(mc.player.getMainHandItem(),mc.level);
    }

    private static TeacupBlock styleOf(ItemStack held, ClientLevel level) {
        if (!(held.getItem() instanceof TeapotItem)) return null;
        var data = held.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data == null) return null;
        var cached=recipes.get(held);
        if (cached==null || cached.data!=data) {
            var contents = TeapotItem.getPourOut(held,level);
            cached=new Brew(data,contents.getItem() instanceof TeacupItem item && item.getBlock() instanceof TeacupBlock tea ? tea : null);
            recipes.put(held,cached);
        }
        return cached.tea;
    }

    private static TeacupBlock readyOnBelt(ClientLevel level) {
        var player=Minecraft.getInstance().player;
        if (player==null) return null;
        var tea=styleOf(player.getOffhandItem(),level);
        for (int i=0; tea==null && i<9; i++) tea=styleOf(player.getInventory().getItem(i),level);
        return tea;
    }

    static int mask(BlockPos pos, BlockState state) {
        var group = groups.computeIfAbsent(pos.immutable(), ignored -> new Group());
        if (group.receipt == state) {
            group.mask = group.receiptMask;
            group.receipt = null;
        } else if (group.state != state) {
            int valid = (1 << TableCupSeats.count(state)) - 1;
            int used = TableCupSeats.filled(state);
            if (group.state != null && state.getBlock() == group.state.getBlock()
                    && state.getValue(BlockStateProperties.HORIZONTAL_FACING) == group.state.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
                group.mask &= valid;
                while (Integer.bitCount(group.mask) > used) group.mask ^= Integer.highestOneBit(group.mask);
                while (Integer.bitCount(group.mask) < used && (valid & ~group.mask) != 0)
                    group.mask |= Integer.lowestOneBit(valid & ~group.mask);
            } else group.mask = (1 << Math.min(TableCupSeats.count(state), used)) - 1;
        }
        group.state = state;
        if (state.getBlock() instanceof TeacupBlock tea) group.style = tea;
        return group.mask;
    }

    static void predicted(BlockPos pos, BlockState state, int mask, int seat) {
        var group = groups.computeIfAbsent(pos.immutable(), ignored -> new Group());
        group.state = state;
        group.mask = mask;
        group.localPour[seat] = state;
        group.observerStart[seat] = 0;
        if (state.getBlock() instanceof TeacupBlock tea) group.style = tea;
        observe(pos);
    }

    public static void authoritative(BlockPos pos, BlockState nativeState, int mask) {
        authoritative(pos,nativeState,mask,-1);
    }

    public static void authoritative(BlockPos pos, BlockState nativeState, int mask, int pouredSeat) {
        if (!isTable(nativeState)) {
            groups.remove(pos);
            return;
        }
        var group = groups.computeIfAbsent(pos.immutable(), ignored -> new Group());
        group.receipt = nativeState;
        int count = TableCupSeats.count(nativeState);
        group.receiptMask = mask & ((1 << count) - 1);
        if (pouredSeat >= 0 && pouredSeat < count && (mask & (1 << pouredSeat)) != 0) {
            if (group.localPour[pouredSeat] != nativeState) group.observerStart[pouredSeat] = Util.getMillis();
            group.localPour[pouredSeat] = null;
        }
        for (int i=0; i<group.observerStart.length; i++) {
            if ((mask & (1<<i)) == 0) group.observerStart[i] = 0;
        }
        var level = Minecraft.getInstance().level;
        if (level != null && level.isLoaded(pos) && level.getBlockState(pos) == nativeState) mask(pos, nativeState);
    }

    static float[] levels(BlockPos pos, BlockState state) {
        int used = mask(pos,state);
        var group=groups.get(pos);
        float[] result = new float[TableCupSeats.count(state)];
        for (int seat = 0; seat < result.length; seat++) {
            if ((used & (1 << seat)) == 0) continue;
            long start = group.observerStart[seat];
            if (start == 0) result[seat] = TeaServing.fraction(pos,seat);
            else {
                float age = (Util.getMillis()-start)/1000f;
                result[seat] = TeaServing.fill((age-.42f)/.80f);
                if (result[seat] >= 1) group.observerStart[seat]=0;
            }
        }
        return result;
    }

    public static boolean steam(BlockState state, BlockPos pos, RandomSource random) {
        if (!KitchenView.enabled()) return false;
        var mc = Minecraft.getInstance();
        if (random.nextInt(8)!=0 || mc.player==null || !pos.closerToCenterThan(mc.player.position(),24)
                || mc.options.particles().get()==ParticleStatus.MINIMAL) return true;
        var levels=levels(pos,state);
        int seat=random.nextInt(levels.length);
        if (levels[seat]>.2f) {
            var cup=TableCupModel.of(state,(TeacupBlock)state.getBlock());
            var p=cup.surface(seat,levels[seat]).add(Vec3.atLowerCornerOf(pos));
            var mist=mc.particleEngine.createParticle(ParticleTypes.CLOUD,p.x,p.y+.008,p.z,0,0,0);
            if (mist!=null) {
                mist.scale(.10f);
                mist.setParticleSpeed((random.nextFloat()-.5)*.002,.007,(random.nextFloat()-.5)*.002);
                mist.setColor(.91f,.90f,.85f);
                mist.setLifetime(8+random.nextInt(5));
            }
        }
        return true;
    }

    public static boolean widePourPuffs(double x, double y, double z) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || !mc.isSameThread() || !KitchenView.enabled()) return false;
        var pos=BlockPos.containing(x,y,z);
        return Math.abs(x-pos.getX()-.5)<.0001 && Math.abs(y-pos.getY()-.35)<.0001
                && Math.abs(z-pos.getZ()-.5)<.0001 && isTable(mc.level.getBlockState(pos));
    }

    static int pick(TableCupModel model, Vec3 eye, Vec3 hit) {
        Vec3 dir = hit.subtract(eye);
        double length = dir.length();
        if (length < .0001) return -1;
        dir = dir.scale(1/length);
        double best = Double.POSITIVE_INFINITY;
        int picked = -1;
        if (Math.abs(dir.y) > .0001) {
            for (int seat = 0; seat < model.count(); seat++) {
                Vec3 top = model.surface(seat,1);
                double t = (top.y-eye.y) / dir.y;
                if (t < 0 || t > length+.20 || t >= best) continue;
                if (model.mouthContains(seat, eye.add(dir.scale(t)), .035)) {
                    best = t;
                    picked = seat;
                }
            }
        }
        if (picked >= 0) return picked;
        // A side-on view can strike the body below its opening.
        int seat = model.closest(hit);
        return hit.y >= 1.45/16 && hit.y <= model.surface(seat,1).y+.065
                && model.mouthContains(seat,hit,.050) ? seat : -1;
    }

    public static VoxelShape outline(BlockState state, BlockPos pos, VoxelShape tray) {
        if (!KitchenView.enabled()) return tray;
        var tea = state.getBlock() instanceof TeacupBlock t ? t : heldTea();
        if (tea == null) return tray;
        var model = TableCupModel.of(state,tea);
        var byTray = outlines.computeIfAbsent(model, ignored -> new IdentityHashMap<>());
        var cached = byTray.get(tray);
        if (cached != null) return cached;
        VoxelShape result = tray;
        for (int seat=0; seat<model.count(); seat++) {
            Vec3 rim = model.surface(seat,1);
            double r = 1.65/16;
            result = Shapes.or(result,Shapes.box(rim.x-r,1/16.,rim.z-r,rim.x+r,rim.y+.012,rim.z+r));
        }
        byTray.put(tray,result);
        return result;
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || visible.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return;
        var eye = event.getCamera().getPosition();
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        boolean enabled = KitchenView.enabled();
        TeacupBlock held = enabled ? heldTea() : null;
        TeacupBlock belt = enabled && held==null ? readyOnBelt(level) : held;
        for (var pos : visible) {
            if (!level.isLoaded(pos) || !event.getFrustum().isVisible(new AABB(pos))) continue;
            var state = level.getBlockState(pos);
            if (!isTable(state)) {
                visible.remove(pos);
                groups.remove(pos);
                continue;
            }
            float[] levels = levels(pos,state);
            var group = groups.get(pos);
            if (enabled && state.getBlock() instanceof EmptyCupBlock) {
                if (mc.player != null && mc.player.canInteractWithBlock(pos,1) && belt!=null
                        && (held!=null || group.style==null)) group.style=belt;
                // Other players can see the finished shell before the first serving reaches this tray.
                if (held==null) {
                    var nearby=level.getNearestPlayer(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,5,
                            e -> e instanceof net.minecraft.world.entity.player.Player p && p!=mc.player
                                    && !p.isSpectator() && p.getMainHandItem().getItem() instanceof TeapotItem);
                    if (nearby!=null) {
                        var offered=styleOf(nearby.getMainHandItem(),level);
                        if (offered!=null) group.style=offered;
                    }
                }
            }
            var style = group.style;
            if (enabled && style==null) style=(TeacupBlock)TeacupRegistry.getBlock(TeacupRegistry.BARLEY_TEA);
            int light = LevelRenderer.getLightColor(level,pos);
            poses.pushPose();
            poses.translate(pos.getX()-eye.x,pos.getY()-eye.y,pos.getZ()-eye.z);
            if (enabled && style != null) TableCupModel.of(state,style).draw(poses,buffers,light,levels);
            else mc.getBlockRenderer().renderSingleBlock(state,poses,buffers,light,OverlayTexture.NO_OVERLAY);
            poses.popPose();
        }
    }

    private TableCupDisplay() {}
}
