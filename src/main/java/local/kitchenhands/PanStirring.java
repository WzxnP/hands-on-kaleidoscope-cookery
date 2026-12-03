package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacer;
import com.github.ysbbbbbb.kaleidoscopecookery.client.resources.ItemRenderReplacerReloadListener;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.impl.client.anim.Easing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector3f;
import org.joml.Quaternionf;
import java.util.function.BooleanSupplier;

/** PotBehavior's utensil drift and SkilletBehavior's individual ingredient landings. */
public final class PanStirring {
    private static final float GOLDEN_ANGLE = (float)(Math.PI * (3.0 - Math.sqrt(5.0)));
    // SkilletBehavior.place in the original south-handled pan's local coordinates.
    private static final float[][][] PLACES = {
        {{0,0}},
        {{2.6f,.4f},{-2.6f,-.4f}},
        {{2.8f,2.2f},{-2.8f,2},{.2f,-2.8f}},
        {{2.9f,2.9f},{-2.9f,2.7f},{2.7f,-2.9f},{-2.8f,-2.8f}}
    };

    private static PanStirring current;
    private final StationView view;
    private final PotBlockEntity pot;
    private final float[] x, z, lift, tilt, pushX, pushZ, delay, rise, spin, progress, twist;
    private final Arrival[] arrivals;
    private record Arrival(float x,float y,float z,Quaternionf rotation,float scale) {}
    private final float[] launchX, launchZ, launchYaw, yaw;
    private final float[] seatedTurn;
    private SpatulaTurn scoop;
    private boolean scoopLanded;
    private int nextScoop=-1;
    private HumanoidArm nextHand;
    private final boolean[] flipped;
    private final PanOil oil;
    private final PanSear browning;
    private float flight;
    private boolean landingSound;
    private final double[] takeoff;
    private double resultAt=Double.NaN;
    private int lastStatus;
    private final ItemStack[] shown;
    private final double[] addedAt;
    private float angle, velocity, previousAngle;
    private boolean tracking, initialized;
    private boolean inContact;
    private final Vector3f lipA = new Vector3f(), lipB = new Vector3f();
    private final Vector3f lastLipA = new Vector3f(), lastLipB = new Vector3f();


    private PanStirring(StationView view, PotBlockEntity pot) {
        this.view = view;
        this.pot = pot;
        int slots = pot.getInputs().size();
        x = new float[slots];
        z = new float[slots];
        pushX = new float[slots];
        pushZ = new float[slots];
        shown = new ItemStack[slots];
        lift = new float[slots];
        tilt = new float[slots];
        addedAt = new double[slots];
        arrivals = new Arrival[slots];
        launchX=new float[slots]; launchZ=new float[slots]; launchYaw=new float[slots]; yaw=new float[slots];
        browning=PanSear.open(pot);
        seatedTurn=browning.yawOffset;
        delay = new float[slots]; rise = new float[slots]; spin = new float[slots];
        progress = new float[slots]; twist = new float[slots]; flipped = browning.flipped;
        takeoff = new double[slots];
        java.util.Arrays.fill(takeoff,Double.POSITIVE_INFINITY);
        lastStatus=pot.getStatus();
        oil=new PanOil(pot.getBlockState().getValue(PotBlock.SHOW_OIL));
        placeIngredients(0);
    }

    static void open(StationView view) {
        if (view.level().getBlockEntity(view.pos()) instanceof PotBlockEntity pot)
            current = new PanStirring(view, pot);
    }

    static void close(StationView view) {
        var pan=current;
        if(pan==null || pan.view!=view) return;
        pan.placeIngredients(0);
        // A confirmed turn finishes when leaving its camera, including during the release or flight.
        if(pan.scoop!=null && !pan.scoopLanded) pan.seatTurn(pan.scoop);
        if(pan.nextScoop>=0 && !pan.shown[pan.nextScoop].isEmpty()) {
            pan.beginScoop(pan.nextScoop,pan.nextHand);
            pan.seatTurn(pan.scoop);
        }
        for(int i=0;i<pan.takeoff.length;i++)
            if(pan.takeoff[i]!=Double.POSITIVE_INFINITY) pan.flipped[i]=!pan.flipped[i];
        current=null;
    }

    static void tickRestingPans() { PanSear.tick(current==null ? null : current.pot); }

    static boolean drop(StationView view,ItemStack held,BooleanSupplier nativeUse) {
        var pan=current;
        var preview=KitchenBar.dropPreview(view);
        if (pan==null || pan.view!=view || preview==null || held.isEmpty()) return nativeUse.getAsBoolean();
        var inputs=pan.pot.getInputs();
        int slot=0;
        while (slot<inputs.size() && !inputs.get(slot).isEmpty()) slot++;
        if (slot==inputs.size()) return nativeUse.getAsBoolean();
        if (pan.shown[slot]!=null && !pan.shown[slot].isEmpty()) pan.placeIngredients(0);
        var origin=preview.origin();
        var expected=held.copyWithCount(1);
        var block=view.toWorld(origin.x,origin.y,origin.z).subtract(view.toWorld(8,0,8)).scale(16);
        var axis=view.toWorld(8,0,16).subtract(view.toWorld(8,0,8));
        var lean=preview.lean();
        // Reproduce SceneRenderer.renderCarried's visible FIXED model at the release frame.
        var rotation=new Quaternionf().rotateY((float)Math.atan2(axis.x,axis.z))
                .rotateX(lean.x()*Mth.DEG_TO_RAD).rotateZ(lean.z()*Mth.DEG_TO_RAD).rotateY(Mth.PI);
        var mc=Minecraft.getInstance();
        if (!mc.getItemRenderer().getModel(expected,mc.level,null,0).isGui3d())
            rotation.rotateX(-62*Mth.DEG_TO_RAD);
        var release=new Arrival((float)block.x,(float)block.y,(float)block.z,rotation,preview.size()*1.08f/16);
        boolean accepted=nativeUse.getAsBoolean();
        // Cookery predicts the insertion into the first free input during useItemOn. Consume the origin only
        // when that exact slot changed to the released stack, so cancelled drops cannot leak into later inputs.
        if (accepted && ItemStack.isSameItemSameComponents(expected,inputs.get(slot))) {
            pan.arrivals[slot]=release;
            pan.placeIngredients(0);
        }
        return accepted;
    }

    static void follow(StationView view, Vector3f point, boolean pressed, ToolMotion tool, float dt) {
        var pan = current;
        if (pan == null || pan.view != view || !(dt > 0)) return;
        dt = Math.min(dt, 0.1f);
        if (WokHandle.usesHandle(view)) pressed=false;
        boolean moving = pressed && point != null && Math.hypot(point.x - 8, point.z - 8) >= 1.5;
        if (moving) {
            float at = (float)Math.atan2(point.z - 8, point.x - 8);
            if (pan.tracking) {
                float delta = (float)Math.IEEEremainder(at - pan.previousAngle, 2 * Math.PI);
                if (Math.abs(delta) < 1.75f && Math.abs(delta) > 0.001f) {
                    float speed = Mth.clamp(delta / dt, -4, 4);
                    pan.velocity = Mth.lerp(1 - (float)Math.exp(-dt * 10), pan.velocity, speed);
                }
            }
            pan.previousAngle = at;
        }
        pan.tracking = moving;
        pan.velocity *= (float)Math.pow(0.5, dt / 0.9);
        if (!WokHandle.usesHandle(view)) pan.angle = (float)Math.IEEEremainder(pan.angle + dt * pan.velocity, Math.PI * 2);
        if (pressed && tool.loweredIntoPan()) pan.trackBlade(tool.lipA, tool.lipB);
        else pan.inContact = false;
        pan.placeIngredients(dt);
    }

    private void trackBlade(Vector3f a, Vector3f b) {
        lastLipA.set(lipA);
        lastLipB.set(lipB);
        toPan(a, lipA);
        toPan(b, lipB);
        // Only the submerged portion of a banked cutting lip can push the food.
        if (lipA.y > 2.55f) lipA.lerp(lipB, (lipA.y - 2.55f) / (lipA.y - lipB.y));
        else if (lipB.y > 2.55f) lipB.lerp(lipA, (lipB.y - 2.55f) / (lipB.y - lipA.y));
        if (!inContact) {
            lastLipA.set(lipA);
            lastLipB.set(lipB);
        }
        inContact = true;
    }

    private void toPan(Vector3f point, Vector3f out) {
        // Convert the moving node from the station frame to the pot renderer's block frame.
        var u = view.facing().getClockWise();
        var v = view.facing().getOpposite();
        float dx = point.x - 8, dz = point.z - 8;
        float bx = u.getStepX() * dx + v.getStepX() * dz;
        float bz = u.getStepZ() * dx + v.getStepZ() * dz;
        float turn = view.turn() * Mth.DEG_TO_RAD;
        float nx = Mth.cos(turn) * bx - Mth.sin(turn) * bz;
        float nz = Mth.sin(turn) * bx + Mth.cos(turn) * bz;
        out.set(nx, point.y, nz);
    }

    static void nudge(StationView view, float sign) {
        if (current != null && current.view == view)
            current.velocity = Math.copySign(Math.max(1.5f, Math.abs(current.velocity)), sign);
    }

    static void scoop(StationView view,Vector3f at,HumanoidArm hand) {
        var pan=current;
        if (pan==null || pan.view!=view || WokHandle.usesHandle(view)
                || !pan.pot.getBlockState().getValue(PotBlock.HAS_OIL) || !pan.pot.hasHeatSource(view.level())) return;
        pan.placeIngredients(0);
        var block=new Vector3f();
        pan.toPan(at,block);
        int nearest=-1;
        float distance=Float.POSITIVE_INFINITY;
        for (int i=0;i<pan.shown.length;i++) {
            if (pan.shown[i].isEmpty() || pan.takeoff[i]!=Double.POSITIVE_INFINITY) continue;
            float dx=pan.x[i]-block.x,dz=pan.z[i]-block.z;
            float cost=dx*dx+dz*dz;
            if (cost<distance) { distance=cost; nearest=i; }
        }
        if(nearest<0) return;
        if (pan.scoop!=null && !pan.scoopLanded) {
            pan.nextScoop=nearest;
            pan.nextHand=hand;
        } else pan.beginScoop(nearest,hand);
    }

    private void beginScoop(int slot,HumanoidArm hand) {
        nextScoop=-1;
        var aim=toStation(x[slot],z[slot],new Vector3f());
        var pose=new Quaternionf();
        boolean right=hand==HumanoidArm.RIGHT;
        HeldToolPose.SPATULA.spatula(view,right,aim.x,aim.z,0,0,true,pose);
        var axle=pose.transform(new Vector3f(-1,-1,0)).add(8,0,8);
        var block=new Vector3f();
        toPan(axle,block);
        float axisYaw=(float)Math.atan2(-block.z,block.x)*Mth.RAD_TO_DEG;
        scoop=new SpatulaTurn(slot,x[slot],z[slot],yaw[slot],axisYaw,right ? 1 : -1);
        scoopLanded=false;
    }

    private Vector3f toStation(float x,float z,Vector3f out) {
        float turn=view.turn()*Mth.DEG_TO_RAD;
        float bx=Mth.cos(turn)*x+Mth.sin(turn)*z,bz=-Mth.sin(turn)*x+Mth.cos(turn)*z;
        var u=view.facing().getClockWise();
        var v=view.facing().getOpposite();
        return out.set(u.getStepX()*bx+u.getStepZ()*bz,0,v.getStepX()*bx+v.getStepZ()*bz);
    }

    static SpatulaTurn turning(StationView view,Vector3f aim) {
        var p=current;
        if(p==null || p.view!=view || p.scoop==null || p.scoop.age()>=SpatulaTurn.END || WokHandle.usesHandle(view)) return null;
        p.toStation(p.scoop.x,p.scoop.z,aim);
        return p.scoop;
    }

    private void seatTurn(SpatulaTurn turn) {
        flipped[turn.slot]=!flipped[turn.slot];
        seatedTurn[turn.slot]+=Mth.wrapDegrees(2*(turn.axisYaw-turn.yaw));
    }

    // SkilletBehavior.tossed: 42 ms after the wrist starts, then 30 ms between pieces.
    // A turn is a half revolution. Keep that side up between strokes, including across a recipe-state update.
    static float launch(StationView view,float power,double start) {
        var pan=current;
        if (pan==null || pan.view!=view) return 0.27f;
        pan.nextScoop=-1;
        if (pan.scoop!=null) {
            if (pan.scoop.age()>=.42f && !pan.scoopLanded) pan.seatTurn(pan.scoop);
            pan.scoop=null;
        }
        pan.landingSound=true;
        pan.flight=0.32f+0.12f*power;
        pan.angle=pan.velocity=0;
        var random=view.level().getRandom();
        int rank=0;
        float end=0.27f;
        for (int i=0;i<pan.shown.length;i++) {
            if (pan.shown[i]==null || pan.shown[i].isEmpty()) continue;
            boolean under=rank>=4 && rank<8;
            int beat=rank==8 ? 4 : under ? rank-4+2 : rank;
            pan.delay[i]=0.042f+0.03f*beat;
            pan.rise[i]=(4.5f+6*power)*(0.85f+0.30f*random.nextFloat())*(under ? .8f : 1);
            pan.spin[i]=(random.nextFloat()*2-1)*25;
            pan.takeoff[i]=start+pan.delay[i];
            pan.launchX[i]=pan.x[i];
            pan.launchZ[i]=pan.z[i];
            pan.launchYaw[i]=pan.yaw[i];
            pan.pushX[i]=pan.pushZ[i]=0;
            pan.progress[i]=0;
            end=Math.max(end,pan.delay[i]+pan.flight);
            rank++;
        }
        return end;
    }

    private void placeIngredients(float dt) {
        var items = pot.getInputs();
        if (items.size() != shown.length) return;
        browning.sync(pot);
        int count = 0;
        for (var item : items) if (!item.isEmpty()) count++;
        double now = WokHandle.time();
        int status=pot.getStatus();
        if (status>=2 && lastStatus<2) resultAt=now;
        if (status<2) resultAt=Double.NaN;
        lastStatus=status;
        var state=pot.getBlockState();
        boolean hot=count>0 && status<2 && pot.hasHeatSource(view.level());
        boolean greased=state.getValue(PotBlock.HAS_OIL);
        oil.frame(dt,greased,state.getValue(PotBlock.SHOW_OIL),hot);
        var handle=state.getValue(PotBlock.FACING);
        var across=handle.getCounterClockWise();
        float cos=Mth.cos(angle),sin=Mth.sin(angle);
        float follow = 1 - (float)Math.exp(-dt * 14);
        float settle = (float)Math.pow(0.5, dt / 0.35f);
        int rank = 0;
        for (int slot = 0; slot < items.size(); slot++) {
            var stack = items.get(slot);
            if (stack.isEmpty()) {
                if (scoop!=null && scoop.slot==slot) scoop=null;
                if (nextScoop==slot) nextScoop=-1;
                shown[slot] = ItemStack.EMPTY;
                arrivals[slot]=null;
                takeoff[slot]=Double.POSITIVE_INFINITY;
                continue;
            }
            boolean added = shown[slot] == null || !ItemStack.isSameItemSameComponents(stack, shown[slot]);
            if (added) {
                if (scoop!=null && scoop.slot==slot) scoop=null;
                if (nextScoop==slot) nextScoop=-1;
                shown[slot] = stack.copyWithCount(1);
                addedAt[slot] = initialized ? now : Double.NEGATIVE_INFINITY;
                pushX[slot] = pushZ[slot] = 0;
                takeoff[slot]=Double.POSITIVE_INFINITY;
            }
            boolean under=rank>=4 && rank<8;
            int index=rank%4;
            // Cookery has a ninth independent slot. It lies in the space left between the original four pairs.
            float[] place=rank==8 ? PLACES[0][0] : PLACES[Math.min(count,4)-1][index];
            float restX=across.getStepX()*place[0]+handle.getStepX()*place[1];
            float restZ=across.getStepZ()*place[0]+handle.getStepZ()*place[1];
            float restYaw=-90*handle.get2DDataValue()+(index*7919%41-20)*1.2f+(under ? 35 : 0)+seatedTurn[slot];
            float weight = added ? 1 : follow;
            float baseX = Mth.lerp(weight, x[slot] - pushX[slot], cos*restX-sin*restZ);
            float baseZ = Mth.lerp(weight, z[slot] - pushZ[slot], sin*restX+cos*restZ);
            float restLift=count>4 && rank<4 ? .6f : 0;
            boolean tossing=takeoff[slot]!=Double.POSITIVE_INFINITY;
            float t=tossing ? Mth.clamp((float)((now-takeoff[slot])/flight),0,1) : 0;
            progress[slot]=t;
            if (tossing) {
                float blend=Easing.inOutCubic(t);
                baseX=Mth.lerp(blend,launchX[slot],restX);
                baseZ=Mth.lerp(blend,launchZ[slot],restZ);
                yaw[slot]=Mth.rotLerp(blend,launchYaw[slot],restYaw);
            } else {
                yaw[slot]=restYaw-angle*Mth.RAD_TO_DEG;
            }
            if (t==1) {
                if (landingSound && pot.getBlockState().getValue(PotBlock.HAS_OIL)) {
                    PanOil.landed(view,x,z,items,ingredientScale(count)*8);
                    landingSound=false;
                }
                flipped[slot]=!flipped[slot];
                takeoff[slot]=Double.POSITIVE_INFINITY;
                progress[slot]=0;
                t=0;
            }
            float age=scoop!=null && scoop.slot==slot ? (float)(now-scoop.start) : Float.POSITIVE_INFINITY;
            boolean onBlade=age<SpatulaTurn.LAND;
            if (scoop!=null && scoop.slot==slot && age>=SpatulaTurn.LAND && !scoopLanded) {
                seatTurn(scoop);
                yaw[slot]=2*scoop.axisYaw-scoop.yaw;
                scoopLanded=true;
            }
            if (age>=SpatulaTurn.END && scoop!=null && scoop.slot==slot) scoop=null;
            if (!tossing && !onBlade && now-addedAt[slot]>=0.32 && hot && greased)
                browning.heat(slot,flipped[slot],dt);
            // Diegesis Tween.hopTo adds sin(pi*t) to the interpolated centre. SkilletBehavior.flip
            // runs two eased quarter turns, changing the browned face when the piece is edge-on.
            float halfTurn=Easing.inOutCubic(t<=.5f ? 2*t : 2*(1-t));
            lift[slot]=restLift+rise[slot]*(float)Math.sin(Math.PI*t);
            tilt[slot]=(t<.5f ? 90 : -90)*halfTurn;
            twist[slot]=spin[slot]*0.5f*halfTurn;
            var release=arrivals[slot];
            float arrival=Mth.clamp((float)(now-addedAt[slot])/(release==null ? .20f : .32f),0,1);
            if (arrival<1) {
                float height=release==null ? 4 : release.y-(1.32f+ingredientScale(count)*.5f+restLift+slot*.004f);
                lift[slot]+=height*(1-arrival)+(release==null ? .8f : 2)*Mth.sin(Mth.PI*arrival);
            } else arrivals[slot]=null;
            x[slot] = baseX + pushX[slot] * settle;
            z[slot] = baseZ + pushZ[slot] * settle;
            if (onBlade) {
                x[slot]=scoop.x;
                z[slot]=scoop.z;
                lift[slot]=restLift+SpatulaTurn.height(age);
                yaw[slot]=scoop.yaw;
            } else if (!tossing && inContact && lift[slot] < 1.45f && arrival >= 1 && dt > 0) pushFromBlade(slot, count);
            pushX[slot] = x[slot] - baseX;
            pushZ[slot] = z[slot] - baseZ;
            rank++;
        }
        if (inContact && count > 1 && dt > 0) separatePieces(count);
        if (nextScoop>=0 && scoop==null) {
            var player=Minecraft.getInstance().player;
            if (status<2 && player!=null && player.getMainHandItem().is(com.github.ysbbbbbb.kaleidoscopecookery.init.tag.TagMod.KITCHEN_SHOVEL))
                beginScoop(nextScoop,nextHand);
            nextScoop=-1;
        }
        initialized = true;
    }

    private void separatePieces(int count) {
        float room = 5 - 8 * ingredientScale(count);
        float spacing = count < 4 ? 2.3f : 1.8f;
        // PotBehavior.shoulder splits a correction between two overlapping ingredients.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < shown.length; i++) {
                if (shown[i].isEmpty() || lift[i] >= 1.45f) continue;
                for (int j = i + 1; j < shown.length; j++) {
                    if (shown[j].isEmpty() || lift[j] >= 1.45f) continue;
                    float dx = x[j] - x[i], dz = z[j] - z[i];
                    float apart = (float)Math.hypot(dx, dz);
                    if (apart >= spacing) continue;
                    float shift = (spacing - apart) * 0.5f;
                    float nx = apart > 0.001f ? dx / apart : Mth.cos(GOLDEN_ANGLE * j);
                    float nz = apart > 0.001f ? dz / apart : Mth.sin(GOLDEN_ANGLE * j);
                    separate(i, -shift * nx, -shift * nz, room);
                    separate(j, shift * nx, shift * nz, room);
                }
            }
        }
    }

    private void separate(int slot, float dx, float dz, float room) {
        if (scoop!=null && scoop.slot==slot && !scoopLanded) return;
        float nx = Mth.clamp(x[slot] + dx, -room, room);
        float nz = Mth.clamp(z[slot] + dz, -room, room);
        pushX[slot] += nx - x[slot];
        pushZ[slot] += nz - z[slot];
        x[slot] = nx;
        z[slot] = nz;
    }

    // Hands-On Delight's PotBehavior.place pushes an ingredient out from under the utensil.
    // Trace the lowered blade between frames so a fast straight stroke cannot skip a piece.
    private void pushFromBlade(int slot, int count) {
        float travel = Math.max(lipA.distance(lastLipA), lipB.distance(lastLipB));
        int samples = Math.max(1, Mth.ceil(travel / 0.65f));
        float room = 5f - 8f * ingredientScale(count);
        float radius = 5.8f * ingredientScale(count);
        for (int i = 1; i <= samples; i++) {
            float t = (float)i / samples;
            float ax = Mth.lerp(t, lastLipA.x, lipA.x), az = Mth.lerp(t, lastLipA.z, lipA.z);
            float ex = Mth.lerp(t, lastLipB.x, lipB.x) - ax, ez = Mth.lerp(t, lastLipB.z, lipB.z) - az;
            float along = Mth.clamp(((x[slot] - ax) * ex + (z[slot] - az) * ez) / Math.max(.0001f, ex * ex + ez * ez), 0, 1);
            float bx = ax + along * ex, bz = az + along * ez;
            float dx = x[slot] - bx, dz = z[slot] - bz;
            float away = (float)Math.hypot(dx, dz);
            if (away >= radius) continue;
            if (away < 0.001f) {
                dx = (lipA.x - lastLipA.x) + (lipB.x - lastLipB.x);
                dz = (lipA.z - lastLipA.z) + (lipB.z - lastLipB.z);
                away = (float)Math.hypot(dx, dz);
                if (away < .001f) {
                    dx = Mth.cos(GOLDEN_ANGLE * slot);
                    dz = Mth.sin(GOLDEN_ANGLE * slot);
                    away = 1;
                }
            }
            x[slot] = Mth.clamp(bx + dx * (radius / away), -room, room);
            z[slot] = Mth.clamp(bz + dz * (radius / away), -room, room);
        }
    }

    private static float ingredientScale(int count) {
        return count == 1 ? 0.47f : count < 4 ? 0.29f : 0.18f;
    }

    static float oilSpread(StationView view) {
        return current!=null && current.view==view ? current.oil.spread() : 1;
    }

    public static boolean render(PotBlockEntity pot, PoseStack poses, MultiBufferSource buffers, int light, int overlay) {
        var pan = current;
        if (pan == null || pan.pot != pot || !pan.view.isFocused()) return false;
        var items = pot.getInputs();
        if (items.size() != pan.shown.length) return false;
        int count = 0;
        for (var stack : items) if (!stack.isEmpty()) count++;
        float scale = ingredientScale(count);
        double now = WokHandle.time();
        // Cookery normally detects shovel hits in its renderer. Absorb those already rendered during focus.
        pot.animationData.preSeed=pot.getSeed();
        pot.animationData.timestamp=-1;
        // Cookery darkens burnt food and advances it toward charcoal in its own renderer.
        if (pot.getStatus()==3) return false;
        if (pan.lastStatus!=pot.getStatus()) pan.placeIngredients(0);
        boolean result=pot.getStatus()>=2 && !pot.hasCarrier();
        if (result && (WokHandle.usesHandle(pan.view) || pan.scoop!=null && !pan.scoopLanded)) pan.resultAt=now;
        float change=result && !Double.isNaN(pan.resultAt) ? Mth.clamp((float)((now-pan.resultAt)/0.24),0,1) : 1;
        if (result && change>=1) return false;
        var renderer = Minecraft.getInstance().getItemRenderer();
        poses.pushPose();
        WokHandle.moveFood(pot,poses);
        pan.oil.render(poses,buffers,light,pan.x,pan.z,items,scale);
        var handle=pot.getBlockState().getValue(PotBlock.FACING);
        for (int i = 0; i < items.size(); i++) {
            var stack = items.get(i);
            if (stack.isEmpty()) continue;
            if (!ItemStack.isSameItemSameComponents(stack, pan.shown[i])) pan.placeIngredients(0);
            float t=pan.progress[i];
            var release=pan.arrivals[i];
            float arrival=Mth.clamp((float)(now-pan.addedAt[i])/.32f,0,1);
            float ease=arrival*(2-arrival);
            float px=release==null ? pan.x[i] : Mth.lerp(ease,release.x,pan.x[i]);
            float pz=release==null ? pan.z[i] : Mth.lerp(ease,release.z,pan.z[i]);
            float shrink=result ? Math.max(0,1-change*1.7f) : 1;
            if (shrink==0) continue;
            poses.pushPose();
            poses.translate(0.5f+px/16, (1.32f+scale*0.5f+pan.lift[i])/16+i*0.00025f,0.5f+pz/16);
            float pitch=pan.tilt[i]+(t>=.5f ? 180 : 0)+(pan.flipped[i] ? 180 : 0)-90;
            var orientation=new Quaternionf().rotationYXZ((pan.yaw[i]+pan.twist[i])*Mth.DEG_TO_RAD,pitch*Mth.DEG_TO_RAD,0);
            if (pan.scoop!=null && pan.scoop.slot==i && !pan.scoopLanded) {
                float axis=pan.scoop.axisYaw*Mth.DEG_TO_RAD;
                orientation.premul(new Quaternionf().rotationAxis(pan.scoop.sign*SpatulaTurn.angle(pan.scoop.age())*Mth.DEG_TO_RAD,
                        Mth.cos(axis),0,-Mth.sin(axis)));
            }
            float size=scale;
            if(release!=null) {
                orientation=new Quaternionf(release.rotation).slerp(orientation,ease);
                size=Mth.lerp(ease,release.scale,scale);
            }
            poses.mulPose(orientation);
            poses.scale(size*shrink,size*shrink,size*shrink);
            pan.browning.render(i,stack,poses,buffers,light,overlay,pot.getLevel());
            poses.popPose();
        }
        poses.popPose();
        if (result && change>0.38f) {
            float grow=(change-.38f)/.62f;
            grow=grow*grow*(3-2*grow);
            var dish=pot.getResult();
            var model=ItemRenderReplacer.getModel(pot.getLevel(),dish,ItemRenderReplacerReloadListener.INSTANCE.pot());
            poses.pushPose();
            poses.translate(.5,.1,.5);
            poses.mulPose(Axis.YN.rotationDegrees(handle.get2DDataValue()*90));
            poses.mulPose(Axis.XN.rotationDegrees(90));
            poses.scale(grow*.5f,grow*.5f,grow*.5f);
            renderer.render(dish,ItemDisplayContext.FIXED,false,poses,buffers,light,overlay,model);
            poses.popPose();
        }
        return true;
    }
}
