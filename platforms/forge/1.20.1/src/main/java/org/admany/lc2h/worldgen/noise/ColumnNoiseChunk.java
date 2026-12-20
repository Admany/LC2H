package org.admany.lc2h.worldgen.noise;

import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

public interface ColumnNoiseChunk {
    boolean lc2h$relocateColumn(int startBlockX, int startBlockZ, RandomState random,
                                NoiseGeneratorSettings settings, Aquifer.FluidPicker fluidPicker);

    void lc2h$setColumnOnly(boolean columnOnly);

    net.minecraft.world.level.block.state.BlockState lc2h$interpolatedState();
}
