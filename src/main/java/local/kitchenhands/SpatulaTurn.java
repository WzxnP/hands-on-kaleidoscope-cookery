package local.kitchenhands;

import net.minecraft.util.Mth;

/** One scoop of a real pan slot. The blade and ingredient share its release clock. */
final class SpatulaTurn {
    static final float LAND = .54f, END = .70f;
    final int slot;
    final float x,z,yaw,axisYaw,sign;
    final double start;

    SpatulaTurn(int slot,float x,float z,float yaw,float axisYaw,float sign) {
        this.slot=slot;
        this.x=x;
        this.z=z;
        this.yaw=yaw;
        this.axisYaw=axisYaw;
        this.sign=sign;
        start=WokHandle.time();
    }

    float age() { return (float)(WokHandle.time()-start); }
    private static float blend(float t) {
        t=Mth.clamp(t,0,1);
        return t*t*(3-2*t);
    }
    static float grip(float t) { return blend(t/.12f)*(1-blend((t-LAND)/(END-LAND))); }
    static float lifted(float t) { return blend((t-.13f)/.17f); }
    static float bladeLift(float t) { return 2.45f*lifted(t)*(1-blend((t-.31f)/.25f)); }
    static float wrist(float t) {
        return 1.24f*blend((t-.20f)/.15f)*(1-blend((t-.35f)/.24f));
    }
    static float height(float t) {
        if(t<.30f) return bladeLift(t);
        float flight=Mth.clamp((t-.30f)/(LAND-.30f),0,1);
        return (1-flight)*(2.45f+8.1f*flight);
    }
    static float angle(float t) {
        if(t<.30f) return 20*blend((t-.18f)/.12f);
        return 20+160*blend((t-.30f)/(LAND-.30f));
    }
}
