package org.admany.lc2h.mixin.accessor.minecraft;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PerlinNoise.class)
public interface PerlinNoiseAccessor {
    @Accessor("noiseLevels")
    ImprovedNoise[] lc2h$noiseLevels();

    @Accessor("amplitudes")
    DoubleList lc2h$amplitudes();

    @Accessor("lowestFreqInputFactor")
    double lc2h$lowestFreqInputFactor();

    @Accessor("lowestFreqValueFactor")
    double lc2h$lowestFreqValueFactor();
}
