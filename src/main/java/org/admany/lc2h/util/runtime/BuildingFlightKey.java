package org.admany.lc2h.util.runtime;

import mcjty.lostcities.varia.ChunkCoord;
import org.admany.lc2h.data.cache.BuildingInfoCacheScope;

public record BuildingFlightKey(BuildingInfoCacheScope scope, ChunkCoord coord) {
}
