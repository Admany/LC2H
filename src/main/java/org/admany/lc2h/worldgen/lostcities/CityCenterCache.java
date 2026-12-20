package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.cityassets.AssetRegistries;
import org.admany.lc2h.worldgen.scope.WorldGenScope;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public final class CityCenterCache {
    private static final int CPU_TILE_SIDE = Math.max(16,
        Integer.getInteger("lc2h.cityCenters.cpuTileSide", 64));
    private static final long RANDOM_MULTIPLIER = 0x5DEECE66DL;
    private static final long RANDOM_ADDEND = 0xBL;
    private static final long RANDOM_MASK = (1L << 48) - 1L;
    private static final long DOUBLE_SCALE = 1L << 53;

    private static final ConcurrentHashMap<Key, PreparedCenters> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<TileKey, float[]> CPU_TILES = new ConcurrentHashMap<>();
    private static final LongAdder HITS = new LongAdder();
    private static final LongAdder MISSES = new LongAdder();
    private static final LongAdder CPU_TILE_HITS = new LongAdder();
    private static final LongAdder CPU_TILE_MISSES = new LongAdder();
    private static final LongAdder CPU_TILE_CANDIDATES = new LongAdder();
    private static final LongAdder CPU_TILED_ASSEMBLIES = new LongAdder();
    private static final LongAdder CPU_TILED_ASSEMBLY_NS = new LongAdder();

    private CityCenterCache() {
    }

    public record Request(Key key, int minX, int minZ, int side, int minRadius, int radiusRange, long chanceLimit) {
        int candidateCount() {
            return side * side;
        }
    }

    public record Key(String scope, String profile, int topLeftX, int topLeftZ, int areaSize) {
    }


    private record TileKey(String scope, String profile, int tileSide, int tileX, int tileZ,
                           int minRadius, int radiusRange, long chanceLimit) {
    }

    public static final class PreparedCenters {
        private final int minX;
        private final int minZ;
        private final int side;
        private final float[] radii;

        private PreparedCenters(int minX, int minZ, int side, float[] radii) {
            this.minX = minX;
            this.minZ = minZ;
            this.side = side;
            this.radii = radii;
        }

        public float radiusAt(int chunkX, int chunkZ) {
            int x = chunkX - minX;
            int z = chunkZ - minZ;
            if (x < 0 || z < 0 || x >= side || z >= side) {
                return 0.0F;
            }
            return radii[x * side + z];
        }

        public int candidateCount() {
            return radii.length;
        }
    }

    public static Request request(IDimensionInfo provider, ChunkCoord multiCoord, int areaSize) {
        return buildRequest(provider, multiCoord, areaSize);
    }

    private static Request buildRequest(IDimensionInfo provider, ChunkCoord multiCoord, int areaSize) {
        if (provider == null || multiCoord == null || areaSize <= 0) {
            return null;
        }
        LostCityProfile profile = provider.getProfile();
        if (profile == null || profile.CITY_CHANCE < 0.0D || profile.isSpace() || profile.isSpheres()) {
            return null;
        }
        try {
            if (provider.getWorld() == null || AssetRegistries.PREDEFINED_CITIES.getNumAssets(provider.getWorld()) > 0) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }

        int radiusChunks = Math.max(0, (profile.CITY_MAXRADIUS + 15) / 16);
        if (radiusChunks <= 0) {
            return null;
        }
        int topLeftX = multiCoord.chunkX() * areaSize;
        int topLeftZ = multiCoord.chunkZ() * areaSize;
        int side = areaSize + radiusChunks * 2;
        int range = Math.max(1, profile.CITY_MAXRADIUS - profile.CITY_MINRADIUS);
        String scope = WorldGenScope.cache(provider).stableText();
        String profileSignature = WorldGenScope.profileSignature(profile);
        Key key = new Key(scope, profileSignature, topLeftX, topLeftZ, areaSize);
        return new Request(key, topLeftX - radiusChunks, topLeftZ - radiusChunks,
            side, profile.CITY_MINRADIUS, range, chanceLimit(profile.CITY_CHANCE));
    }

    public static PreparedCenters get(IDimensionInfo provider,
                                      LostCityProfile profile,
                                      ChunkCoord topLeft,
                                      int areaSize) {
        if (provider == null || profile == null || topLeft == null) {
            return null;
        }
        Key key = new Key(WorldGenScope.cache(provider).stableText(), WorldGenScope.profileSignature(profile),
            topLeft.chunkX(), topLeft.chunkZ(), areaSize);
        PreparedCenters prepared = CACHE.get(key);
        if (prepared == null) {
            MISSES.increment();
        } else {
            HITS.increment();
        }
        if (prepared != null) {
            return prepared;
        }

        Request request = buildRequest(provider,
            new ChunkCoord(topLeft.dimension(), Math.floorDiv(topLeft.chunkX(), areaSize), Math.floorDiv(topLeft.chunkZ(), areaSize)),
            areaSize);
        if (request == null) {
            return null;
        }
        PreparedCenters computed = assembleCpuTiles(request);
        PreparedCenters raced = CACHE.putIfAbsent(key, computed);
        return raced == null ? computed : raced;
    }

    public static void clearAll() {
        CACHE.clear();
        CPU_TILES.clear();
        HITS.reset();
        MISSES.reset();
        CPU_TILE_HITS.reset();
        CPU_TILE_MISSES.reset();
        CPU_TILE_CANDIDATES.reset();
        CPU_TILED_ASSEMBLIES.reset();
        CPU_TILED_ASSEMBLY_NS.reset();
    }

    static PreparedCenters assembleCpuTiles(Request request) {
        long start = System.nanoTime();
        int tileSide = tileSideFor(request.side());
        float[] radii = new float[request.candidateCount()];
        int minTileX = Math.floorDiv(request.minX(), tileSide);
        int maxTileX = Math.floorDiv(request.minX() + request.side() - 1, tileSide);
        int minTileZ = Math.floorDiv(request.minZ(), tileSide);
        int maxTileZ = Math.floorDiv(request.minZ() + request.side() - 1, tileSide);
        for (int tileX = minTileX; tileX <= maxTileX; tileX++) {
            int tileMinX = tileX * tileSide;
            int fromX = Math.max(request.minX(), tileMinX);
            int toX = Math.min(request.minX() + request.side(), tileMinX + tileSide);
            for (int tileZ = minTileZ; tileZ <= maxTileZ; tileZ++) {
                int tileMinZ = tileZ * tileSide;
                int fromZ = Math.max(request.minZ(), tileMinZ);
                int toZ = Math.min(request.minZ() + request.side(), tileMinZ + tileSide);
                TileKey tileKey = new TileKey(request.key().scope(), request.key().profile(), tileSide, tileX, tileZ,
                    request.minRadius(), request.radiusRange(), request.chanceLimit());
                float[] tile = CPU_TILES.get(tileKey);
                if (tile == null) {
                    final boolean[] installed = {false};
                    tile = CPU_TILES.computeIfAbsent(tileKey, ignored -> {
                        installed[0] = true;
                        CPU_TILE_MISSES.increment();
                        return computeCpuTile(tileMinX, tileMinZ, tileSide, request);
                    });
                    if (!installed[0]) {
                        CPU_TILE_HITS.increment();
                    }
                } else {
                    CPU_TILE_HITS.increment();
                }
                for (int chunkX = fromX; chunkX < toX; chunkX++) {
                    int source = (chunkX - tileMinX) * tileSide + (fromZ - tileMinZ);
                    int target = (chunkX - request.minX()) * request.side() + (fromZ - request.minZ());
                    System.arraycopy(tile, source, radii, target, toZ - fromZ);
                }
            }
        }
        CPU_TILED_ASSEMBLIES.increment();
        CPU_TILED_ASSEMBLY_NS.add(System.nanoTime() - start);
        return new PreparedCenters(request.minX(), request.minZ(), request.side(), radii);
    }

    private static int tileSideFor(int requestSide) {
        int bounded = Math.max(16, Math.min(CPU_TILE_SIDE, requestSide));
        int side = 16;
        while (side < bounded && side < CPU_TILE_SIDE) {
            side <<= 1;
        }
        return Math.min(side, CPU_TILE_SIDE);
    }

    private static float[] computeCpuTile(int minX, int minZ, int tileSide, Request request) {
        float[] result = new float[tileSide * tileSide];
        int index = 0;
        for (int x = 0; x < tileSide; x++) {
            int chunkX = minX + x;
            for (int z = 0; z < tileSide; z++) {
                int chunkZ = minZ + z;
                long centerSeed = (long) chunkZ * 797003437L + (long) chunkX * 295075153L;
                if (firstDoubleNumerator(centerSeed) < request.chanceLimit()) {
                    long radiusSeed = (long) chunkZ * 100001653L + (long) chunkX * 295075153L;
                    result[index] = request.minRadius() + firstRandomInt(radiusSeed, request.radiusRange());
                }
                index++;
            }
        }
        CPU_TILE_CANDIDATES.add(result.length);
        return result;
    }

    private static long chanceLimit(double chance) {
        if (!(chance > 0.0D)) {
            return 0L;
        }
        if (chance >= 1.0D) {
            return DOUBLE_SCALE;
        }
        return (long) Math.ceil(chance * 0x1.0p53);
    }

    private static long firstDoubleNumerator(long seed) {
        long state = nextSeed((seed ^ RANDOM_MULTIPLIER) & RANDOM_MASK);
        long high = state >>> 22;
        state = nextSeed(state);
        long low = state >>> 21;
        return (high << 27) + low;
    }

    private static int firstRandomInt(long seed, int bound) {
        if (bound <= 1) {
            return 0;
        }
        long state = nextSeed((seed ^ RANDOM_MULTIPLIER) & RANDOM_MASK);
        int bits = (int) (state >>> 17);
        if ((bound & -bound) == bound) {
            return (int) ((bound * (long) bits) >> 31);
        }
        int value = bits % bound;
        while (bits - value + (bound - 1) < 0) {
            state = nextSeed(state);
            bits = (int) (state >>> 17);
            value = bits % bound;
        }
        return value;
    }

    private static long nextSeed(long state) {
        return (state * RANDOM_MULTIPLIER + RANDOM_ADDEND) & RANDOM_MASK;
    }
}
