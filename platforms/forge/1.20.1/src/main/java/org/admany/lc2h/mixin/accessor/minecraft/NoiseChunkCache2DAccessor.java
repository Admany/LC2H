package org.admany.lc2h.mixin.accessor.minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$Cache2D")
public interface NoiseChunkCache2DAccessor {
    @Accessor("lastPos2D")
    void lc2h$setLastPos2D(long value);

    @Accessor("lastValue")
    void lc2h$setLastValue(double value);
}
