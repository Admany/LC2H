package org.admany.lc2h.worldgen.lostcities;

import com.mojang.logging.LogUtils;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import mcjty.lostcities.worldgen.lost.MultiChunk;
import org.admany.lc2h.mixin.accessor.lostcities.MultiChunkAccessor;
import org.admany.lc2h.worldgen.async.snapshot.MultiChunkSnapshot;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

public final class MultiBuildingFootprintAudit {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("lc2h.multibuilding.footprintAudit", "false"));
    private static final int MAX_LOGGED = 50;
    private static final LongAdder CHECKED = new LongAdder();
    private static final LongAdder VIOLATIONS = new LongAdder();
    private static final AtomicInteger LOGGED = new AtomicInteger();

    private MultiBuildingFootprintAudit() {
    }

    public static boolean enabled() {
        return ENABLED;
    }

    public static void audit(IDimensionInfo provider, MultiChunk multiChunk) {
        if (!ENABLED || provider == null || multiChunk == null) {
            return;
        }
        MultiChunkAccessor accessor = (MultiChunkAccessor) multiChunk;
        ChunkCoord topLeft = accessor.lc2h$getTopLeft();
        int areaSize = accessor.lc2h$getAreaSize();
        if (topLeft == null || areaSize <= 0) {
            return;
        }
        var profile = provider.getProfile();
        for (int dx = 0; dx < areaSize; dx++) {
            for (int dz = 0; dz < areaSize; dz++) {
                ChunkCoord coord = new ChunkCoord(topLeft.dimension(), topLeft.chunkX() + dx, topLeft.chunkZ() + dz);
                MultiChunkSnapshot.MultiChunkCell cell = MultiChunkSnapshot.describeCell(multiChunk, coord);
                if (cell == null || cell.name() == null || cell.name().isBlank()) {
                    continue;
                }
                CHECKED.increment();
                String reason = null;
                if (!BuildingInfo.isCityRaw(coord, provider, profile)) {
                    reason = "outside_city";
                } else if (BuildingInfo.hasHighway(coord, provider, profile)) {
                    reason = "highway";
                }
                if (reason != null) {
                    VIOLATIONS.increment();
                    if (LOGGED.incrementAndGet() <= MAX_LOGGED) {
                        LOGGER.warn("LC2H_FOOTPRINT_AUDIT reason={} building={} chunk={},{}",
                            reason, cell.name(), coord.chunkX(), coord.chunkZ());
                    }
                }
            }
        }
    }

    public static String diagnostics() {
        return String.format("checked=%d violations=%d", CHECKED.sum(), VIOLATIONS.sum());
    }
}
