package org.admany.lc2h.worldgen.lostcities;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.admany.lc2h.worldgen.terrain.HighwayLevelIndex;

public final class HighwayPotentialBenchmark {
    private static volatile long sink;

    public static void main(String[] args) {
        for (double chance : new double[]{0.01, 0.2}) {
            for (int max : new int[]{80, 200}) {
                HighwayCityCenterIndex index = new HighwayCityCenterIndex(chance, 50, max);
                for (int x = -64; x < 64; x++) {
                    for (int z = -64; z < 64; z++) {
                        if (Float.floatToRawIntBits(scalar(x, z, chance, max))
                            != Float.floatToRawIntBits(index.overlap(x, z))) {
                            throw new AssertionError("Parity at " + x + "," + z);
                        }
                    }
                }
                for (int i = 0; i < 4; i++) {
                    run(index, chance, max, false);
                    run(index, chance, max, true);
                }
                long[] before = new long[7];
                long[] after = new long[7];
                long[] cold = new long[7];
                for (int i = 0; i < before.length; i++) {
                    before[i] = run(index, chance, max, false);
                    after[i] = run(index, chance, max, true);
                    cold[i] = run(new HighwayCityCenterIndex(chance, 50, max), chance, max, true);
                }
                Arrays.sort(before);
                Arrays.sort(after);
                Arrays.sort(cold);
                System.out.printf("chance=%.2f radius=%d queries=16384 scalar=%.3fms tiled=%.3fms cold=%.3fms speedup=%.2fx checksum=%d%n",
                    chance, max, before[3] / 1e6, after[3] / 1e6, cold[3] / 1e6, (double) before[3] / after[3], sink);
            }
        }
        benchmarkRoutes();
    }

    private static void benchmarkRoutes() {
        Random random = new Random(123456789);
        List<HighwayLevelIndex.Interval> intervals = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            int start = random.nextInt(4096) - 2048;
            intervals.add(new HighwayLevelIndex.Interval(start, start + random.nextInt(512), random.nextInt(5)));
        }
        intervals.sort(Comparator.comparingInt(HighwayLevelIndex.Interval::min)
            .thenComparingInt(HighwayLevelIndex.Interval::max).thenComparingInt(HighwayLevelIndex.Interval::level));
        HighwayLevelIndex index = new HighwayLevelIndex(intervals);
        for (int x = -4096; x <= 4096; x++) {
            if (linearLevel(intervals, x) != index.levelAt(x)) throw new AssertionError("Route parity");
        }
        for (int i = 0; i < 5; i++) {
            routeRun(intervals, index, false);
            routeRun(intervals, index, true);
        }
        long[] before = new long[7];
        long[] after = new long[7];
        for (int i = 0; i < 7; i++) {
            before[i] = routeRun(intervals, index, false);
            after[i] = routeRun(intervals, index, true);
        }
        Arrays.sort(before);
        Arrays.sort(after);
        System.out.printf("routeIntervals=64 queries=262144 linear=%.3fms indexed=%.3fms speedup=%.2fx checksum=%d%n",
            before[3] / 1e6, after[3] / 1e6, (double) before[3] / after[3], sink);
    }

    private static long routeRun(List<HighwayLevelIndex.Interval> intervals, HighwayLevelIndex index, boolean indexed) {
        long sum = 0;
        long start = System.nanoTime();
        for (int i = 0; i < 262144; i++) {
            int x = (i & 8191) - 4096;
            sum += indexed ? index.levelAt(x) : linearLevel(intervals, x);
        }
        long elapsed = System.nanoTime() - start;
        sink = sum;
        return elapsed;
    }

    private static int linearLevel(List<HighwayLevelIndex.Interval> intervals, int x) {
        int level = -1;
        for (HighwayLevelIndex.Interval interval : intervals) {
            if (interval.min() > x) break;
            if (x <= interval.max()) level = level < 0 ? interval.level() : Math.min(level, interval.level());
        }
        return level;
    }

    private static long run(HighwayCityCenterIndex index, double chance, int max, boolean tiled) {
        long checksum = 0;
        long start = System.nanoTime();
        for (int x = -64; x < 64; x++) {
            for (int z = -64; z < 64; z++) {
                float result = tiled ? index.overlap(x, z) : scalar(x, z, chance, max);
                checksum += Float.floatToRawIntBits(result);
            }
        }
        long elapsed = System.nanoTime() - start;
        sink = checksum;
        return elapsed;
    }

    private static float scalar(int x, int z, double chance, int max) {
        int offset = (max + 15) / 16;
        float sum = 0;
        for (int cx = x - offset; cx <= x + offset; cx++) {
            for (int cz = z - offset; cz <= z + offset; cz++) {
                if (HighwayCityCenterIndex.firstDouble((long) cz * 797003437L + (long) cx * 295075153L) >= chance) continue;
                float radius = 50 + HighwayCityCenterIndex.firstInt((long) cz * 100001653L + (long) cx * 295075153L,
                    Math.max(1, max - 50));
                double dx = (double) (cx - x) * 16;
                double dz = (double) (cz - z) * 16;
                double distance = dx * dx + dz * dz;
                if (distance < radius * radius) sum += (float) ((radius - Math.sqrt(distance)) / radius);
            }
        }
        return sum;
    }
}
