package org.admany.lc2h.mixin.lostcities.highway;

import org.admany.lc2h.util.runtime.PotentialStripe;
import mcjty.lostcities.worldgen.highway.ApproximateCityPotential;
import mcjty.lostcities.worldgen.lost.CityRarityMap;
import org.admany.lc2h.worldgen.lostcities.HighwayCityCenterIndex;
import it.unimi.dsi.fastutil.longs.Long2FloatLinkedOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = ApproximateCityPotential.class, remap = false)
public abstract class MixinApproximateCityPotentialCache {
    @Unique private static final int LC2H_MAX_POTENTIALS = Math.max(16_384,
        Integer.getInteger("lc2h.highway.potentialCacheSize", 262_144));
    @Unique private static final int LC2H_CACHE_STRIPES = 64;
    @Unique private static final int LC2H_MAX_PER_STRIPE =
        Math.max(256, (LC2H_MAX_POTENTIALS + LC2H_CACHE_STRIPES - 1) / LC2H_CACHE_STRIPES);

    @Shadow @Final private double cityChance;
    @Shadow @Final private int cityMinRadius;
    @Shadow @Final private int cityMaxRadius;
    @Shadow @Final private int spawnDistance1;
    @Shadow @Final private int spawnDistance2;
    @Shadow @Final private double spawnMultiplier1;
    @Shadow @Final private double spawnMultiplier2;
    @Shadow @Final private CityRarityMap rarityMap;
    @Shadow @Final private ApproximateCityPotential.Modifier modifier;

    @Unique
    private final PotentialStripe[] lc2h$potentialStripes = lc2h$newStripes();

    @Unique private volatile HighwayCityCenterIndex lc2h$centers;

    @Overwrite
    public float getPotential(int chunkX, int chunkZ) {
        long key = lc2h$key(chunkX, chunkZ);
        PotentialStripe stripe = lc2h$potentialStripes[lc2h$stripe(key)];
        float cached = stripe.get(key);
        if (!Float.isNaN(cached)) {
            return cached;
        }

        float factor = cityChance < 0.0D
            ? rarityMap.getCityFactor(chunkX, chunkZ)
            : lc2h$getCenterOverlap(chunkX, chunkZ);
        if (spawnDistance2 > 0) {
            double blockX = (double) chunkX * 16.0D;
            double blockZ = (double) chunkZ * 16.0D;
            double distance = Math.sqrt(blockX * blockX + blockZ * blockZ);
            double multiplier;
            if (distance <= spawnDistance1) {
                multiplier = spawnMultiplier1;
            } else if (distance >= spawnDistance2) {
                multiplier = spawnMultiplier2;
            } else {
                double position = (distance - spawnDistance1) / (spawnDistance2 - spawnDistance1);
                multiplier = spawnMultiplier1 + position * (spawnMultiplier2 - spawnMultiplier1);
            }
            factor *= (float) multiplier;
        }
        factor = modifier.modify(chunkX, chunkZ, factor);
        float result = Math.min(Math.max(factor, 0.0F), 1.0F);

        return stripe.putIfAbsent(key, result);
    }

    @Unique
    private float lc2h$getCenterOverlap(int chunkX, int chunkZ) {
        HighwayCityCenterIndex centers = lc2h$centers;
        if (centers == null) {
            synchronized (lc2h$potentialStripes) {
                centers = lc2h$centers;
                if (centers == null) {
                    centers = new HighwayCityCenterIndex(cityChance, cityMinRadius, cityMaxRadius);
                    lc2h$centers = centers;
                }
            }
        }
        return centers.overlap(chunkX, chunkZ);
    }

    @Unique
    private static PotentialStripe[] lc2h$newStripes() {
        PotentialStripe[] stripes = new PotentialStripe[LC2H_CACHE_STRIPES];
        for (int i = 0; i < stripes.length; i++) {
            stripes[i] = new PotentialStripe(LC2H_MAX_PER_STRIPE);
        }
        return stripes;
    }

    @Unique
    private static long lc2h$key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | Integer.toUnsignedLong(chunkZ);
    }

    @Unique
    private static int lc2h$stripe(long key) {
        long mixed = key ^ (key >>> 33) ^ (key << 11);
        return (int) mixed & (LC2H_CACHE_STRIPES - 1);
    }

}
