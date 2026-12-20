package org.admany.lc2h.worldgen.async.planner;

import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.util.cache.CacheTtl;
import org.admany.lc2h.worldgen.dag.LostCityDagScheduler;
import org.admany.lc2h.worldgen.noise.CheapChunkNoiseField;
import org.admany.lc2h.worldgen.async.warmup.AsyncChunkWarmup;
import org.admany.quantified.core.common.util.TaskScheduler;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class AsyncTerrainFeaturePlanner {
    private static final ConcurrentHashMap<ChunkCoord, Long> COMPUTATION_CACHE = new ConcurrentHashMap<>();
    private static final long COMPUTATION_CACHE_TTL_MS = Math.max(30_000L,
        Long.getLong("lc2h.terrainFeature.cacheTtlMs", TimeUnit.MINUTES.toMillis(20)));
    private static final int COMPUTATION_CACHE_PRUNE_SCAN = Math.max(128,
        Integer.getInteger("lc2h.terrainFeature.cachePruneScan", 512));
    private static final int COMPUTATION_CACHE_PRUNE_EVERY = Math.max(64,
        Integer.getInteger("lc2h.terrainFeature.cachePruneEvery", 128));
    private static final AtomicInteger COMPUTATION_CACHE_PRUNE_COUNTER = new AtomicInteger(0);

    private AsyncTerrainFeaturePlanner() {
    }

    public static void preSchedule(IDimensionInfo provider, ChunkCoord coord) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(coord, "coord");

        if (!AsyncChunkWarmup.shouldAcceptPreschedule()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (CacheTtl.markIfFresh(COMPUTATION_CACHE, coord, COMPUTATION_CACHE_TTL_MS, now)) {
            return;
        }
        maybePrune(now);

        boolean debugLogging = AsyncChunkWarmup.isWarmupDebugLoggingEnabled();

        if (debugLogging) {
            LC2H.LOGGER.debug("Starting preSchedule for {}", coord);
        }
        long startTime = System.nanoTime();

        if (LostCityDagScheduler.isEnabled()) {
            LostCityDagScheduler.submitTerrainFeatures(provider, coord)
                .whenComplete((result, throwable) -> {
                    if (throwable != null) {
                        COMPUTATION_CACHE.remove(coord);
                        LC2H.LOGGER.error("Kernel terrain feature computation failed for {}: {}", coord, throwable.getMessage());
                        return;
                    }
                    if (debugLogging) {
                        long endTime = System.nanoTime();
                        LC2H.LOGGER.debug("Finished kernel terrain feature compute for {} in {} ms", coord, (endTime - startTime) / 1_000_000);
                    }
                });
            return;
        }

        PlannerBatchQueue.enqueue(provider, coord, PlannerTaskKind.TERRAIN_FEATURE,
            () -> runTerrainFeatureComputation(coord, provider, debugLogging, startTime));
    }



    private static void computeTerrainModifications(ChunkCoord coord, IDimensionInfo provider) {
        precomputeNoiseData(coord);

        precomputeHeightModifications(coord, provider);

        precomputeBuildingExcavations(coord, provider);

        precomputeRuinPlacements(coord, provider);

        precomputePaletteVariations(coord, provider);

        precomputeConnectivityData(coord, provider);

        warmTerrainCaches(coord, provider);
    }

    private static void precomputeNoiseData(ChunkCoord coord) {
        double[] field = CheapChunkNoiseField.getOrCompute(coord);
        for (int x = 0; x < 16; x++) {
            int row = x << 4;
            for (int z = 0; z < 16; z++) {
                cacheNoiseValue(coord, x, z, field[row | z]);
            }
        }
    }

    private static void precomputeHeightModifications(ChunkCoord coord, IDimensionInfo provider) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean isStreet = isStreetPosition(coord, x, z, provider);
                boolean isBuildingBase = isBuildingBasePosition(coord, x, z, provider);

                int baseHeight = 62;
                int modifiedHeight = baseHeight;

                if (isStreet) {
                    modifiedHeight = baseHeight - 2;
                } else if (isBuildingBase) {
                    modifiedHeight = baseHeight + 1;
                }

                double noise = getCachedNoise(coord, x, z);
                modifiedHeight += (int)(noise * 3);

                cacheHeightModification(coord, x, z, modifiedHeight);
            }
        }
    }

    private static void precomputeBuildingExcavations(ChunkCoord coord, IDimensionInfo provider) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (isBuildingPosition(coord, x, z, provider)) {
                    int excavationDepth = calculateExcavationDepth(coord, x, z, provider);
                    cacheExcavationData(coord, x, z, excavationDepth);
                }
            }
        }
    }

    private static void precomputeRuinPlacements(ChunkCoord coord, IDimensionInfo provider) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (shouldPlaceRuin(coord, x, z, provider)) {
                    String ruinType = determineRuinType(coord, x, z, provider);
                    cacheRuinData(coord, x, z, ruinType);
                }
            }
        }
    }

    private static void precomputePaletteVariations(ChunkCoord coord, IDimensionInfo provider) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                String materialPalette = determineMaterialPalette(coord, x, z, provider);
                cacheMaterialPalette(coord, x, z, materialPalette);
            }
        }
    }

    private static void precomputeConnectivityData(ChunkCoord coord, IDimensionInfo provider) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean connectedNorth = isConnected(coord, x, z, 0, -1, provider);
                boolean connectedSouth = isConnected(coord, x, z, 0, 1, provider);
                boolean connectedEast = isConnected(coord, x, z, 1, 0, provider);
                boolean connectedWest = isConnected(coord, x, z, -1, 0, provider);
                cacheConnectivityData(coord, x, z, connectedNorth, connectedSouth, connectedEast, connectedWest);
            }
        }
    }

    private static void warmTerrainCaches(ChunkCoord coord, IDimensionInfo provider) {
    }

    private static boolean isStreetPosition(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return (x % 8 == 0) || (z % 8 == 0);
    }

    private static boolean isBuildingBasePosition(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return !isStreetPosition(coord, x, z, provider) && (x % 4 == 1) && (z % 4 == 1);
    }

    private static boolean isBuildingPosition(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return isBuildingBasePosition(coord, x, z, provider);
    }

    private static int calculateExcavationDepth(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return 3;
    }

    private static boolean shouldPlaceRuin(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return (x + z) % 16 == 0;
    }

    private static String determineRuinType(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return "small_ruin";
    }

    private static String determineMaterialPalette(ChunkCoord coord, int x, int z, IDimensionInfo provider) {
        return "stone_palette";
    }

    private static boolean isConnected(ChunkCoord coord, int x, int z, int dx, int dz, IDimensionInfo provider) {
        int nx = x + dx;
        int nz = z + dz;
        if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16) {
            return false;
        }
        return isStreetPosition(coord, x, z, provider) == isStreetPosition(coord, nx, nz, provider);
    }

    private static void cacheNoiseValue(ChunkCoord coord, int x, int z, double noise) {
    }

    private static double getCachedNoise(ChunkCoord coord, int x, int z) {
        return 0.0;
    }

    private static void cacheHeightModification(ChunkCoord coord, int x, int z, int height) {
    }

    private static void cacheExcavationData(ChunkCoord coord, int x, int z, int depth) {
    }

    private static void cacheRuinData(ChunkCoord coord, int x, int z, String type) {
    }

    private static void cacheMaterialPalette(ChunkCoord coord, int x, int z, String palette) {
    }

    private static void cacheConnectivityData(ChunkCoord coord, int x, int z, boolean n, boolean s, boolean e, boolean w) {
    }

    public static void shutdown() {
        try {
            LC2H.LOGGER.info("AsyncTerrainFeaturePlanner: Shutting down");
            COMPUTATION_CACHE.clear();

            LC2H.LOGGER.info("AsyncTerrainFeaturePlanner: Shutdown complete");
        } catch (Exception e) {
            LC2H.LOGGER.error("AsyncTerrainFeaturePlanner: Error during shutdown", e);
        }
    }

    public static void pruneExpiredEntries() {
        long now = System.currentTimeMillis();
        CacheTtl.pruneExpired(COMPUTATION_CACHE, COMPUTATION_CACHE_TTL_MS, COMPUTATION_CACHE_PRUNE_SCAN, now);
    }

    private static void maybePrune(long nowMs) {
        if (COMPUTATION_CACHE_TTL_MS <= 0L) {
            return;
        }
        int count = COMPUTATION_CACHE_PRUNE_COUNTER.incrementAndGet();
        if (count >= COMPUTATION_CACHE_PRUNE_EVERY) {
            COMPUTATION_CACHE_PRUNE_COUNTER.set(0);
            CacheTtl.pruneExpired(COMPUTATION_CACHE, COMPUTATION_CACHE_TTL_MS, COMPUTATION_CACHE_PRUNE_SCAN, nowMs);
        }
    }

    private static void runTerrainFeatureComputation(ChunkCoord coord, IDimensionInfo provider, boolean debugLogging, long startTime) {
        try {
            computeTerrainModifications(coord, provider);

            if (debugLogging) {
                long endTime = System.nanoTime();
                LC2H.LOGGER.debug("Finished terrain feature compute for {} in {} ms", coord, (endTime - startTime) / 1_000_000);
            }
        } catch (Throwable t) {
            LC2H.LOGGER.error("Terrain feature computation failed for {}: {}", coord, t.getMessage());
        }
    }
}
