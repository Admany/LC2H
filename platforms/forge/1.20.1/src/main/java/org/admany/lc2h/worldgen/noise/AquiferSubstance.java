package org.admany.lc2h.worldgen.noise;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;

public interface AquiferSubstance {
    BlockState lc2h$substance(DensityFunction.FunctionContext context, double density);
}