package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ChoppingBoardBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.ChoppingBoardBlockEntity;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.Box;
import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.api.scene.Transform;
import com.pockyl.diegesis.impl.client.focus.Projector;
import local.kitchenhands.mixin.BookNodeAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** Keeps the actual, pickable recipe book within reach while the cook orbits or zooms. */
final class RecipeBookMount implements StationBehavior {
    private static final float DEPTH = 1.1f;
    private static final Box BOUNDS = new Box(new Vector3f(-4.82f, -0.35f, -3.6f), new Vector3f(4.82f, 1.4f, 3.8f));
    private Transform lastHome;
    private final KitchenHands.Station station;
    private final Vector3f reference;
    private BakedModel lastModel;
    private AABB workspace;
    private ResourceLocation foodId;
    private Direction foodFacing;
    private int foodStages;
    private AABB foodBounds;

    RecipeBookMount(KitchenHands.Station station) {
        this.station=station;
        reference=switch (station) {
            case BOARD -> new Vector3f(15.83f,15.72f,-4);
            case POT -> new Vector3f(16.33f,20.22f,-17);
            case SOUP -> new Vector3f(16.33f,21.22f,-4);
            case TEA -> new Vector3f(3.54f,15.64f,-11.96f);
            case STEAM -> new Vector3f(16.33f,27.22f,-4);
            default -> null;
        };
    }

    @Override public void onSceneReady(StationView view) { lastHome = null; }

    static NodeDefinition definition() {
        return NodeDefinition.builder("book_open").collider(BOUNDS).build();
    }

    @Override public void frame(StationView view, float dt) {
        if (!view.isFocused() || !Projector.isValid()) return;
        var node = view.node("book_open").orElse(null);
        if (!(node instanceof BookNodeAccess instance)) return;
        var window = Minecraft.getInstance().getWindow();
        float width = window.getGuiScaledWidth(), height = window.getGuiScaledHeight();
        var forward = ray(width / 2, height / 2);
        var leftRay = ray(0, height / 2);
        var leftEdge = leftRay.scale(DEPTH / leftRay.dot(forward)).subtract(forward.scale(DEPTH));
        var left = leftEdge.normalize();
        var front = forward.reverse();
        var up = left.cross(front).normalize();
        double perPixel = leftEdge.length() * 2 / width;
        // The full spread is about 9.7 model units wide. Leave the bottom of the screen to cooking.
        float spread = Math.min(Math.min(width * 0.46f, height * 0.86f), Math.max(164, width * 0.345f));
        float centerX = Math.max(15, width * 0.041f) + spread / 2;
        float centerY = Math.max(spread * 0.43f + 8, height * (width < height * 1.25f ? 0.21f : 0.27f));
        if (station==KitchenHands.Station.MILL || station==KitchenHands.Station.SPIT) {
            // A turning beam sweeps an entire circle. Reserve it even while the beam is edge-on.
            // Taller windows have space for the complete book above the far side of the mill.
            boolean landscape=width>=height*1.25f;
            if (landscape) spread=Math.min(spread,width*(station==KitchenHands.Station.MILL ? .317f : .36f));
            centerX=spread*.55f+Math.max(7,width*.019f);
            centerY=spread*.43f+Math.max(7,height*(landscape ? .055f : .02f));
        }
        // Use the original station's book position. Keep the enlarged pages inside narrow windows.
        if (reference!=null) {
            float rackOffset=station==KitchenHands.Station.STEAM ? station.surfaceHeight(view)-16 : 0;
            var source=Projector.toScreen(view.toWorld(reference.x,reference.y+rackOffset,reference.z));
            if (source!=null) {
                float maxX=width-7, maxY=height-12;
                if (station==KitchenHands.Station.BOARD || station==KitchenHands.Station.SOUP || station==KitchenHands.Station.STEAM) {
                    var edge=workspaceEdge(view);
                    // The open cover extends beyond both pages. Fit the entire book alongside
                    // the utensil, or above it when a narrow window offers more usable room there.
                    float leftRoom=Math.max(0,(edge.x-14)/1.10f);
                    float topRoom=Math.max(0,(edge.y-12)/.86f);
                    if (leftRoom>=Math.min(topRoom,spread) && leftRoom>=32) {
                        spread=Math.min(spread,leftRoom);
                        maxX=Math.min(maxX,edge.x-7);
                    } else if (topRoom>=32) {
                        spread=Math.min(spread,topRoom);
                        maxY=Math.min(maxY,edge.y-7);
                    }
                }
                centerX=Mth.clamp(source.x,spread*.55f+7,maxX-spread*.55f);
                centerY=Mth.clamp(source.y,spread*.43f+5,maxY-spread*.43f);
            }
        }
        Vec3 home = Projector.camera().add(forward.scale(DEPTH))
                .add(left.scale((width / 2 - centerX) * perPixel)).add(up.scale((height / 2 - centerY) * perPixel));

        // Use the station axes, including the actual sublevel transform, for position and picking.
        Vec3 origin = view.toWorld(0, 0, 0);
        Vec3 x = view.toWorld(16, 0, 0).subtract(origin).normalize();
        Vec3 y = view.toWorld(0, 16, 0).subtract(origin).normalize();
        Vec3 z = view.toWorld(0, 0, 16).subtract(origin).normalize();
        var offset = local(home.subtract(origin), x, y, z).mul(16);
        var basis = new Matrix3f(local(left, x, y, z), local(front, x, y, z), local(up, x, y, z));
        var rotation = basis.getNormalizedRotation(new Quaternionf());
        var angles = rotation.getEulerAnglesYXZ(new Vector3f()).mul((float) (180 / Math.PI));
        float scale = (float) (spread * perPixel * 16 / 9.7);
        if (lastHome != null && lastHome.pos().distanceSquared(offset) < 1e-7f
                && lastHome.rotation().distanceSquared(angles) < 1e-6f
                && Math.abs(lastHome.scale().x() - scale) < 1e-5f) return;
        // Book uses the base transform for fitting, dragging and page hits. Give this scene
        // instance its own home, leaving the reader's animated transform and shared scene intact.
        lastHome = new Transform(offset, angles, new Vector3f(scale));
        instance.kitchenhands$setBookHome(NodeDefinition.builder("book_open").transform(lastHome).collider(BOUNDS).build());
    }

    private Vector2f workspaceEdge(StationView view) {
        var state=view.level().getBlockState(view.pos());
        var model=Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        if (lastModel!=model) {
            lastModel=model;
            workspace=meshBounds(model,null);
            foodId=null;
        }
        var edge=new Vector2f(Float.POSITIVE_INFINITY);
        projectBounds(view,workspace,edge);
        if (station==KitchenHands.Station.BOARD && view.level().getBlockEntity(view.pos()) instanceof ChoppingBoardBlockEntity board
                && !board.getCurrentCutStack().isEmpty() && board.getModelId()!=null) {
            var id=board.getModelId();
            var facing=state.getValue(ChoppingBoardBlock.FACING);
            if (!id.equals(foodId) || facing!=foodFacing || foodStages!=board.getMaxCutCount()) {
                foodId=id;
                foodFacing=facing;
                foodStages=board.getMaxCutCount();
                foodBounds=null;
                var models=Minecraft.getInstance().getModelManager();
                for (int i=0;i<=foodStages;i++) {
                    var key=ModelResourceLocation.standalone(id.withPath("chopping_board/"+id.getPath()+"/"+i));
                    var mesh=models.getModel(key);
                    if (mesh==models.getMissingModel()) continue;
                    var box=meshBounds(mesh,facing);
                    if (box!=null) foodBounds=foodBounds==null ? box : foodBounds.minmax(box);
                }
            }
            // Reserve all cut stages at once so the book stays still between strokes.
            projectBounds(view,foodBounds,edge);
        }
        return edge;
    }

    private static AABB meshBounds(BakedModel model,Direction foodFacing) {
        var min=new Vector3f(Float.POSITIVE_INFINITY);
        var max=new Vector3f(Float.NEGATIVE_INFINITY);
        var p=new Vector3f();
        for (var face : ToolContact.faces(model)) {
            int[] data=face.getVertices();
            for (int i=0;i<data.length;i+=data.length/4) {
                p.set(Float.intBitsToFloat(data[i]),Float.intBitsToFloat(data[i+1]),Float.intBitsToFloat(data[i+2]));
                if (foodFacing!=null) p.sub(.5f,0,.5f).rotateY(foodFacing.get2DDataValue()*Mth.HALF_PI).add(.5f,.125f,.5f);
                min.min(p);
                max.max(p);
            }
        }
        return Float.isFinite(min.x) ? new AABB(min.x,min.y,min.z,max.x,max.y,max.z) : null;
    }

    private static void projectBounds(StationView view,AABB box,Vector2f edge) {
        if (box==null) return;
        var xAxis=view.facing().getClockWise();
        var zAxis=view.facing().getOpposite();
        for (int i=0;i<8;i++) {
            float x=(float)((i&1)==0 ? box.minX : box.maxX)*16-8;
            float y=(float)((i&2)==0 ? box.minY : box.maxY)*16;
            float z=(float)((i&4)==0 ? box.minZ : box.maxZ)*16-8;
            var p=Projector.toScreen(view.toWorld(8+x*xAxis.getStepX()+z*xAxis.getStepZ(),y,
                    8+x*zAxis.getStepX()+z*zAxis.getStepZ()));
            if (p!=null) edge.min(p);
        }
    }

    private static Vec3 ray(float x, float y) {
        var d = Projector.rayAt(x, y).direction();
        return new Vec3(d.x, d.y, d.z);
    }

    private static Vector3f local(Vec3 v, Vec3 x, Vec3 y, Vec3 z) {
        return new Vector3f((float) v.dot(x), (float) v.dot(y), (float) v.dot(z));
    }
}
