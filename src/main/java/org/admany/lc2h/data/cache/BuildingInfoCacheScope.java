package org.admany.lc2h.data.cache;

import mcjty.lostcities.api.LostChunkCharacteristics;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.lost.BuildingInfo;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;

public final class BuildingInfoCacheScope {
    public final ConcurrentMap<ChunkCoord, LostChunkCharacteristics> cityInfo = new ConcurrentHashMap<>();

    public final ConcurrentMap<ChunkCoord, LostChunkCharacteristics> nativeCharacteristics = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, CompletableFuture<LostChunkCharacteristics>> nativeCharacteristicFlights = new ConcurrentHashMap<>();

    public final ConcurrentMap<ChunkCoord, CompletableFuture<LostChunkCharacteristics>> characteristicFlights = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, BuildingInfo> buildingInfo = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, Integer> cityLevel = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, Boolean> cityRaw = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, Boolean> highway = new ConcurrentHashMap<>();
    public final ConcurrentMap<ChunkCoord, Long> multiHeightStats = new ConcurrentHashMap<>();
    public final ConcurrentMap<Map.Entry<ChunkCoord, ChunkCoord>, Boolean> multiBoundary = new ConcurrentHashMap<>();

    public final ConcurrentMap<ChunkCoord, ReentrantLock> buildingLocks = new ConcurrentHashMap<>();

    public void clear() {
        cityInfo.clear();
        nativeCharacteristics.clear();
        nativeCharacteristicFlights.clear();
        characteristicFlights.clear();
        buildingInfo.clear();
        cityLevel.clear();
        cityRaw.clear();
        highway.clear();
        multiHeightStats.clear();
        multiBoundary.clear();
        buildingLocks.clear();
    }
}
