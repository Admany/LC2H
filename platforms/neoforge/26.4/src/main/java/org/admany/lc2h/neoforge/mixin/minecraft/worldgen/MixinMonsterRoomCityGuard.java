package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import mcjty.lostcities.setup.Registration;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.MonsterRoomFeature;
import org.admany.lc2h.neoforge.worldgen.lostcities.CityFeatureGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MonsterRoomFeature.class)
public class MixinMonsterRoomCityGuard {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void lc2h$keepDungeonsOutOfCities(WorldGenLevel level,
                                              ChunkGenerator generator,
                                              RandomSource random,
                                              BlockPos origin,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (!CityFeatureGuard.DUNGEONS) {
            return;
        }
        IDimensionInfo info;
        try {
            info = Registration.LOSTCITY_FEATURE.get().getDimensionInfo(level);
        } catch (Throwable ignored) {
            return;
        }
        if (info == null) {
            return;
        }
        int minX = (origin.getX() - CityFeatureGuard.DUNGEON_REACH) >> 4;
        int maxX = (origin.getX() + CityFeatureGuard.DUNGEON_REACH) >> 4;
        int minZ = (origin.getZ() - CityFeatureGuard.DUNGEON_REACH) >> 4;
        int maxZ = (origin.getZ() + CityFeatureGuard.DUNGEON_REACH) >> 4;
        try {
            for (int cx = minX; cx <= maxX; cx++) {
                for (int cz = minZ; cz <= maxZ; cz++) {
                    if (BuildingInfo.isCity(new ChunkCoord(info.getType(), cx, cz), info)) {
                        CityFeatureGuard.dungeonBlocked();
                        cir.setReturnValue(false);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
            return;
        }
        CityFeatureGuard.dungeonAllowed();
    }
}