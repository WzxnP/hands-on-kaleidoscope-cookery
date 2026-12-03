package local.kitchenhands.mixin;

import com.pockyl.diegesis.impl.client.focus.FocusScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = FocusScreen.class, remap = false)
public interface DrawerAccess {
    @Invoker("slotAt")
    static int kitchenhands$slotAt(double x, double y) { throw new AssertionError(); }

    @Invoker("panelY")
    static int kitchenhands$panelY() { throw new AssertionError(); }
}
