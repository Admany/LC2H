package org.admany.lc2h.neoforge.mixin.accessor.minecraft;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$FlatCache")
public interface NoiseChunkFlatCacheAccessor {
    @Accessor("values")
    double[] lc2h$values();

    @Accessor("sizeXZ")
    int lc2h$sizeXZ();

    @Mutable
    @Accessor("sizeXZ")
    void lc2h$setSizeXZ(int value);

    @Accessor("noiseFiller")
    DensityFunction lc2h$noiseFiller();
}