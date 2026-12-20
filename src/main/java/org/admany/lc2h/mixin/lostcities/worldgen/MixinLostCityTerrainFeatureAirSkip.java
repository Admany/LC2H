package org.admany.lc2h.mixin.lostcities.worldgen;

import mcjty.lostcities.worldgen.ChunkDriver;
import mcjty.lostcities.worldgen.LostCityTerrainFeature;
import org.admany.lc2h.worldgen.lostcities.SectionCacheAirSkip;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = LostCityTerrainFeature.class, remap = false)
public abstract class MixinLostCityTerrainFeatureAirSkip {
    @Redirect(method = "moveDown",
        at = @At(value = "INVOKE",
            target = "Lmcjty/lostcities/worldgen/ChunkDriver;current(III)Lmcjty/lostcities/worldgen/ChunkDriver;",
            ordinal = 0),
        remap = false)
    private ChunkDriver lc2h$skipAirMoveDown(ChunkDriver driver, int x, int y, int z,
                                             int columnX, int columnZ, int height, int maxBuildLimit) {
        return driver.current(x, SectionCacheAirSkip.Access.start(driver, x, y, z, height), z);
    }

    @Redirect(method = "moveUp",
        at = @At(value = "INVOKE",
            target = "Lmcjty/lostcities/worldgen/ChunkDriver;current(III)Lmcjty/lostcities/worldgen/ChunkDriver;",
            ordinal = 0),
        remap = false)
    private ChunkDriver lc2h$skipAirMoveUp(ChunkDriver driver, int x, int y, int z,
                                           int columnX, int columnZ, int height, boolean doWater) {
        int floor = driver.getRegion().getMinBuildHeight();
        return driver.current(x, SectionCacheAirSkip.Access.start(driver, x, y, z, floor), z);
    }
}
