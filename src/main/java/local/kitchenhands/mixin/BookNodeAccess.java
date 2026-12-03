package local.kitchenhands.mixin;

import com.pockyl.diegesis.api.scene.NodeDefinition;
import com.pockyl.diegesis.impl.client.scene.NodeInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = NodeInstance.class, remap = false)
public interface BookNodeAccess {
    @Mutable @Accessor("definition")
    void kitchenhands$setBookHome(NodeDefinition definition);
}
