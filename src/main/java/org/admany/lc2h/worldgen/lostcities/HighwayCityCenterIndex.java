package org.admany.lc2h.worldgen.lostcities;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class HighwayCityCenterIndex {
    private static final int TILE_BITS = 4;
    private static final int TILE_SIZE = 1 << TILE_BITS;
    private static final long MULTIPLIER = 0x5DEECE66DL;
    private static final long ADDEND = 0xBL;
    private static final long MASK = (1L << 48) - 1;
    private final double chance;
    private final int minRadius;
    private final int maxRadius;
    private final int capacity;
    private final ConcurrentHashMap<Long, int[][]> tiles = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Tile> order = new ConcurrentLinkedQueue<>();
    private final ThreadLocal<HotTiles> hotTiles = ThreadLocal.withInitial(HotTiles::new);

    public HighwayCityCenterIndex(double chance, int minRadius, int maxRadius) {
        this(chance, minRadius, maxRadius, 256);
    }

    HighwayCityCenterIndex(double chance, int minRadius, int maxRadius, int capacity) {
        this.chance = chance;
        this.minRadius = minRadius;
        this.maxRadius = maxRadius;
        this.capacity = Math.max(1, capacity);
    }

    public float overlap(int chunkX, int chunkZ) {
        int offset = (maxRadius + 15) / 16;
        float factor = 0;
        HotTiles hot = hotTiles.get();
        for (int x = chunkX - offset; x <= chunkX + offset; x++) {
            int z = chunkZ - offset;
            while (z <= chunkZ + offset) {
                int[][] tile = tile(x >> TILE_BITS, z >> TILE_BITS, hot);
                int end = Math.min(chunkZ + offset, z | (TILE_SIZE - 1));
                int[] row = tile[x & (TILE_SIZE - 1)];
                int startLocal = z & (TILE_SIZE - 1);
                int endLocal = end & (TILE_SIZE - 1);
                int baseZ = z & -TILE_SIZE;
                for (int i = 0; i < row.length; i += 2) {
                    int localZ = row[i];
                    if (localZ < startLocal) continue;
                    if (localZ > endLocal) break;
                    float radius = row[i + 1];
                    double dx = (double) (x - chunkX) * 16.0D;
                    double dz = (double) (baseZ + localZ - chunkZ) * 16.0D;
                    double distance = dx * dx + dz * dz;
                    if (distance < radius * radius) {
                        factor += (float) ((radius - Math.sqrt(distance)) / radius);
                    }
                }
                z = end + 1;
            }
        }
        return factor;
    }

    private int[][] tile(int tileX, int tileZ, HotTiles hot) {
        long key = (long) tileX << 32 | Integer.toUnsignedLong(tileZ);
        int slot = (int) (key ^ (key >>> 32) * 0x9E3779B9L) & 63;
        if (hot.values[slot] != null && hot.keys[slot] == key) return hot.values[slot];
        int[][] result = tileShared(key, tileX, tileZ);
        hot.keys[slot] = key;
        hot.values[slot] = result;
        return result;
    }

    private int[][] tileShared(long key, int tileX, int tileZ) {
        int[][] existing = tiles.get(key);
        if (existing != null) return existing;
        int[][] built = new int[TILE_SIZE][];
        int range = Math.max(1, maxRadius - minRadius);
        for (int x = 0; x < TILE_SIZE; x++) {
            int centerX = (tileX << TILE_BITS) + x;
            int[] row = new int[TILE_SIZE * 2];
            int count = 0;
            for (int z = 0; z < TILE_SIZE; z++) {
                int centerZ = (tileZ << TILE_BITS) + z;
                long seed = (long) centerZ * 797003437L + (long) centerX * 295075153L;
                if (firstDouble(seed) >= chance) continue;
                row[count++] = z;
                row[count++] = minRadius + firstInt((long) centerZ * 100001653L
                    + (long) centerX * 295075153L, range);
            }
            built[x] = java.util.Arrays.copyOf(row, count);
        }
        existing = tiles.putIfAbsent(key, built);
        if (existing != null) return existing;
        order.add(new Tile(key, built));
        while (tiles.size() > capacity) {
            Tile oldest = order.poll();
            if (oldest == null) break;
            tiles.remove(oldest.key, oldest.radii);
        }
        return built;
    }

    static double firstDouble(long externalSeed) {
        long seed = (externalSeed ^ MULTIPLIER) & MASK;
        seed = (seed * MULTIPLIER + ADDEND) & MASK;
        long high = seed >>> 22;
        seed = (seed * MULTIPLIER + ADDEND) & MASK;
        return ((high << 27) + (seed >>> 21)) * 0x1.0p-53;
    }

    static int firstInt(long externalSeed, int bound) {
        long seed = (externalSeed ^ MULTIPLIER) & MASK;
        seed = (seed * MULTIPLIER + ADDEND) & MASK;
        int bits = (int) (seed >>> 17);
        int mask = bound - 1;
        if ((bound & mask) == 0) return (int) ((bound * (long) bits) >> 31);
        int value = bits % bound;
        while (bits - value + mask < 0) {
            seed = (seed * MULTIPLIER + ADDEND) & MASK;
            bits = (int) (seed >>> 17);
            value = bits % bound;
        }
        return value;
    }

    int tileCount() {
        return tiles.size();
    }

    private static final class HotTiles {
        private final long[] keys = new long[64];
        private final int[][][] values = new int[64][][];
    }

    private record Tile(long key, int[][] radii) { }
}
