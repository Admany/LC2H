package org.admany.lc2h.mixin.accessor.minecraft;

import net.minecraft.world.level.levelgen.Aquifer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Aquifer.FluidStatus.class)
public interface AquiferFluidStatusAccessor {
    @Accessor("fluidLevel")
    int lc2h$fluidLevel();
}
