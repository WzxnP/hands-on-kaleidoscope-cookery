package local.kitchenhands.mixin;

import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.PotBlockEntity;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = PotBlockEntity.class, remap = false)
public interface WokStateAccess {
    @Accessor("stirFryCount")
    int kitchenhands$remainingStirs();

    @Accessor("carrier")
    Ingredient kitchenhands$carrier();
}