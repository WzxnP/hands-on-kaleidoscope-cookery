package local.kitchenhands;

import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

final class KettleSounds {
    static final SoundEvent WHISTLE = sound("kettle.whistle");
    static final SoundEvent SIMMER = sound("kettle.simmer");
    private static final SoundEvent POUR = sound("kettle.pour");
    private static final SoundEvent QUICK = sound("kettle.pour_quick");

    static void stream(StationView view, String cup, boolean quick) {
        var random = view.level().getRandom();
        view.playSound(SoundEvents.BOTTLE_FILL, cup, 0.55f, 1.05f + random.nextFloat() * 0.10f);
        view.playSound(quick ? QUICK : POUR, cup, 0.35f, 1.35f + random.nextFloat() * 0.10f);
    }

    static void stream(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.world.phys.Vec3 cup, boolean quick) {
        var random = level.getRandom();
        var channel = net.minecraft.sounds.SoundSource.BLOCKS;
        level.playLocalSound(cup.x,cup.y,cup.z,SoundEvents.BOTTLE_FILL,channel,.55f,1.05f+random.nextFloat()*.10f,false);
        level.playLocalSound(cup.x,cup.y,cup.z,quick ? QUICK : POUR,channel,.35f,1.35f+random.nextFloat()*.10f,false);
    }

    private static SoundEvent sound(String path) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(KitchenHands.ID, path));
    }

    private KettleSounds() {}
}
