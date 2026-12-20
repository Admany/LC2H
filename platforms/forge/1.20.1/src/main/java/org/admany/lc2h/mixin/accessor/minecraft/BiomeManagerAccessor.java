package org.admany.lc2h.mixin.accessor.minecraft;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BiomeManager.class)
public interface BiomeManagerAccessor {
    @Accessor("noiseBiomeSource")
    BiomeManager.NoiseBiomeSource lc2h$getNoiseBiomeSource();

    @Accessor("biomeZoomSeed")
    long lc2h$getBiomeZoomSeed();
}
