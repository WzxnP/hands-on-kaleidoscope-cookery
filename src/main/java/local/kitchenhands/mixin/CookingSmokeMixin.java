package local.kitchenhands.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pockyl.diegesis.api.client.DiegesisClient;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.CampfireSmokeParticle;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(CampfireSmokeParticle.class)
abstract class CookingSmokeMixin extends TextureSheetParticle {
    protected CookingSmokeMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Override public void render(VertexConsumer vertices, Camera camera, float partialTick) {
        var station = DiegesisClient.focusedStation().orElse(null);
        if (station == null || !station.isFocused() || !station.type().id().getNamespace().equals("kitchenhands")) {
            super.render(vertices, camera, partialTick);
            return;
        }
        var pos = station.pos();
        double dx = x - (pos.getX() + 0.5), dz = z - (pos.getZ() + 0.5);
        double dy = y - pos.getY();
        // Large campfire billboards close to the pot can fill the whole cooking view.
        float fade = Mth.clamp((float)((2.25 - dx*dx - dz*dz) / 1.25), 0, 1)
                * Mth.clamp((float)(2.8 - dy), 0, 1) * Mth.clamp((float)(dy + 1.2), 0, 1);
        float original = alpha;
        alpha *= 1 - 0.94f * fade;
        try {
            super.render(vertices, camera, partialTick);
        } finally {
            alpha = original;
        }
    }
}