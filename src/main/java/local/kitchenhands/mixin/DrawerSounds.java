package local.kitchenhands.mixin;

import com.pockyl.diegesis.impl.client.focus.UiSounds;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = UiSounds.class, remap = false)
public interface DrawerSounds {
    @Invoker("pickUp")
    static void kitchenhands$pickUp(Vec3 at) { throw new AssertionError(); }
}
