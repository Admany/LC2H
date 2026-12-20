package org.admany.lc2h.mixin.accessor.minecraft;

import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NormalNoise.class)
public interface NormalNoiseAccessor {
    @Accessor("first")
    PerlinNoise lc2h$first();

    @Accessor("second")
    PerlinNoise lc2h$second();

    @Accessor("valueFactor")
    double lc2h$valueFactor();
}
