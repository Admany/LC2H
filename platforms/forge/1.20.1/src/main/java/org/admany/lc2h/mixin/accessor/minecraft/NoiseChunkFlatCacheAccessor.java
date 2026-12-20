package org.admany.lc2h.mixin.accessor.minecraft;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$FlatCache")
public interface NoiseChunkFlatCacheAccessor {
    @Accessor("values")
    double[][] lc2h$values();

    @Mutable
    @Accessor("values")
    void lc2h$setValues(double[][] values);

    @Accessor("noiseFiller")
    DensityFunction lc2h$noiseFiller();
}
