package org.admany.lc2h.mixin.accessor.minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$CacheOnce")
public interface NoiseChunkCacheOnceAccessor {
    @Accessor("lastCounter")
    void lc2h$setLastCounter(long value);

    @Accessor("lastArrayCounter")
    void lc2h$setLastArrayCounter(long value);

    @Accessor("lastValue")
    void lc2h$setLastValue(double value);

    @Accessor("lastArray")
    void lc2h$setLastArray(double[] value);
}
