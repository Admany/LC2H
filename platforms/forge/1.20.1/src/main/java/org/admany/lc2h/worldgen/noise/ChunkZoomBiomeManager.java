package org.admany.lc2h.worldgen.noise;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.LinearCongruentialGenerator;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.admany.lc2h.mixin.accessor.minecraft.BiomeManagerAccessor;
import org.apache.logging.log4j.LogManager;

import java.util.concurrent.atomic.AtomicLong;

public final class ChunkZoomBiomeManager extends BiomeManager {
    public static final boolean ENABLED =
        !"false".equalsIgnoreCase(System.getProperty("lc2h.surfaceBiomeCache", "true"));
    private static final int VERIFY_LIMIT = Integer.getInteger("lc2h.surfaceBiomeCache.verify", 0);
    private static final AtomicLong VERIFIED = new AtomicLong();
    private static final AtomicLong VERIFY_BAD = new AtomicLong();

    private final BiomeManager parent;
    private final NoiseBiomeSource source;
    private final long seed;
    private final int qx0;
    private final int qz0;
    private final int qy0;
    private final int sizeY;
    private final Holder<Biome>[] biomes;
    private final double[] fiddles;
    private final boolean[] fiddled;

    @SuppressWarnings("unchecked")
    private ChunkZoomBiomeManager(BiomeManager parent, NoiseBiomeSource source, long seed, ChunkAccess chunk) {
        super(source, seed);
        this.parent = parent;
        this.source = source;
        this.seed = seed;

        this.qx0 = (chunk.getPos().getMinBlockX() >> 2) - 1;
        this.qz0 = (chunk.getPos().getMinBlockZ() >> 2) - 1;
        this.qy0 = ((chunk.getMinBuildHeight() - 2) >> 2);
        int qyMax = ((chunk.getMaxBuildHeight() + 1 - 2) >> 2) + 1;
        this.sizeY = qyMax - qy0 + 1;
        int cells = 6 * 6 * sizeY;
        this.biomes = (Holder<Biome>[]) new Holder[cells];
        this.fiddles = new double[cells * 3];
        this.fiddled = new boolean[cells];
    }

    public static BiomeManager wrap(BiomeManager manager, ChunkAccess chunk) {
        if (!ENABLED || manager == null || chunk == null || manager instanceof ChunkZoomBiomeManager
            || !(manager instanceof BiomeManagerAccessor accessor)) {
            return manager;
        }
        NoiseBiomeSource source = accessor.lc2h$getNoiseBiomeSource();
        if (source == null) {
            return manager;
        }
        return new ChunkZoomBiomeManager(manager, source, accessor.lc2h$getBiomeZoomSeed(), chunk);
    }

    private int index(int qx, int qy, int qz) {
        int lx = qx - qx0;
        int lz = qz - qz0;
        int ly = qy - qy0;
        if (lx < 0 || lx >= 6 || lz < 0 || lz >= 6 || ly < 0 || ly >= sizeY) {
            return -1;
        }
        return (ly * 6 + lz) * 6 + lx;
    }

    private Holder<Biome> noise(int idx, int qx, int qy, int qz) {
        Holder<Biome> holder = biomes[idx];
        if (holder == null) {
            holder = source.getNoiseBiome(qx, qy, qz);
            biomes[idx] = holder;
        }
        return holder;
    }

    private void ensureFiddles(int idx, int qx, int qy, int qz) {
        if (fiddled[idx]) {
            return;
        }
        long s = LinearCongruentialGenerator.next(seed, qx);
        s = LinearCongruentialGenerator.next(s, qy);
        s = LinearCongruentialGenerator.next(s, qz);
        s = LinearCongruentialGenerator.next(s, qx);
        s = LinearCongruentialGenerator.next(s, qy);
        s = LinearCongruentialGenerator.next(s, qz);
        int o = idx * 3;
        fiddles[o] = fiddle(s);
        s = LinearCongruentialGenerator.next(s, seed);
        fiddles[o + 1] = fiddle(s);
        s = LinearCongruentialGenerator.next(s, seed);
        fiddles[o + 2] = fiddle(s);
        fiddled[idx] = true;
    }

    private static double fiddle(long s) {
        double d = (double) Math.floorMod(s >> 24, 1024) / 1024.0;
        return (d - 0.5) * 0.9;
    }

    @Override
    public Holder<Biome> getBiome(BlockPos pos) {
        int i = pos.getX() - 2;
        int j = pos.getY() - 2;
        int k = pos.getZ() - 2;
        int l = i >> 2;
        int m = j >> 2;
        int n = k >> 2;
        int base = index(l, m, n);
        if (base < 0 || index(l + 1, m + 1, n + 1) < 0) {
            return parent.getBiome(pos);
        }
        Holder<Biome> result = resolve(l, m, n, i, j, k);
        if (VERIFY_LIMIT > 0 && VERIFIED.get() < VERIFY_LIMIT) {
            verify(pos, result);
        }
        return result;
    }

    private Holder<Biome> resolve(int l, int m, int n, int i, int j, int k) {
        Holder<Biome> first = noise(index(l, m, n), l, m, n);
        boolean uniform = true;
        for (int c = 1; c < 8 && uniform; c++) {
            int cx = (c & 4) == 0 ? l : l + 1;
            int cy = (c & 2) == 0 ? m : m + 1;
            int cz = (c & 1) == 0 ? n : n + 1;
            uniform = noise(index(cx, cy, cz), cx, cy, cz) == first;
        }
        if (uniform) {
            return first;
        }

        double fx = (double) (i & 3) / 4.0;
        double fy = (double) (j & 3) / 4.0;
        double fz = (double) (k & 3) / 4.0;
        int best = 0;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int c = 0; c < 8; c++) {
            boolean lowX = (c & 4) == 0;
            boolean lowY = (c & 2) == 0;
            boolean lowZ = (c & 1) == 0;
            int cx = lowX ? l : l + 1;
            int cy = lowY ? m : m + 1;
            int cz = lowZ ? n : n + 1;
            double dx = lowX ? fx : fx - 1.0;
            double dy = lowY ? fy : fy - 1.0;
            double dz = lowZ ? fz : fz - 1.0;
            int idx = index(cx, cy, cz);
            ensureFiddles(idx, cx, cy, cz);
            int o = idx * 3;
            double ax = dz + fiddles[o + 2];
            double ay = dy + fiddles[o + 1];
            double az = dx + fiddles[o];
            double distance = ax * ax + ay * ay + az * az;
            if (bestDistance > distance) {
                best = c;
                bestDistance = distance;
            }
        }
        int bx = (best & 4) == 0 ? l : l + 1;
        int by = (best & 2) == 0 ? m : m + 1;
        int bz = (best & 1) == 0 ? n : n + 1;
        return noise(index(bx, by, bz), bx, by, bz);
    }

    private void verify(BlockPos pos, Holder<Biome> result) {
        long checked = VERIFIED.incrementAndGet();
        Holder<Biome> expected = parent.getBiome(pos);
        if (expected != result && !expected.equals(result)) {
            VERIFY_BAD.incrementAndGet();
        }
        if (checked == VERIFY_LIMIT) {
            LogManager.getLogger("LC2H").info("[LC2H] surface biome cache verify: checked={} bad={}",
                checked, VERIFY_BAD.get());
        }
    }
}
