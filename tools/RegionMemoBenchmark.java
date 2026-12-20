package org.admany.lc2h.worldgen.terrain;

import java.util.Arrays;
import java.util.function.IntBinaryOperator;

public final class RegionMemoBenchmark {
    private static volatile long sink;

    public static void main(String[] args) {
        for (int side : new int[]{40, 64}) {
            long beforeSum = scan(side, RegionMemoBenchmark::sample);
            long afterSum = scan(side, new RegionIntMemo(-32, -48, side,
                RegionMemoBenchmark::sample)::get);
            if (beforeSum != afterSum) throw new AssertionError("Result mismatch");
            int[] calls = {0};
            scan(side, (x, z) -> { calls[0]++; return sample(x, z); });
            int directCalls = calls[0];
            calls[0] = 0;
            scan(side, new RegionIntMemo(-32, -48, side,
                (x, z) -> { calls[0]++; return sample(x, z); })::get);
            int memoCalls = calls[0];
            for (int i = 0; i < 10; i++) { run(side, false); run(side, true); }
            long[] before = new long[9];
            long[] after = new long[9];
            for (int i = 0; i < 9; i++) {
                if ((i & 1) == 0) { before[i] = run(side, false); after[i] = run(side, true); }
                else { after[i] = run(side, true); before[i] = run(side, false); }
            }
            Arrays.sort(before);
            Arrays.sort(after);
            System.out.printf("synthetic side=%d calls=%d->%d before=%.3fms after=%.3fms speedup=%.2fx checksum=%d%n",
                side, directCalls, memoCalls, before[4] / 1e6, after[4] / 1e6,
                (double) before[4] / after[4], sink);
        }
    }

    private static long run(int side, boolean memoized) {
        long start = System.nanoTime();
        IntBinaryOperator sampler = memoized
            ? new RegionIntMemo(-32, -48, side, RegionMemoBenchmark::sample)::get
            : RegionMemoBenchmark::sample;
        sink = scan(side, sampler);
        return System.nanoTime() - start;
    }

    private static long scan(int side, IntBinaryOperator sampler) {
        long sum = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int z = 0; z < side; z++) {
                for (int x = 0; x < side; x++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx;
                            int nz = z + dz;
                            if ((dx == 0 && dz == 0) || nx < 0 || nz < 0 || nx >= side || nz >= side) continue;
                            sum += sampler.applyAsInt(nx - 32, nz - 48);
                        }
                    }
                }
            }
        }
        return sum;
    }

    private static int sample(int x, int z) {
        long value = (long) x * 341873128712L + (long) z * 132897987541L;
        for (int i = 0; i < 32; i++) {
            value ^= value >>> 27;
            value *= 0x94D049BB133111EBL;
        }
        return (value & 7) == 0 ? 71 + (int) (value & 3) * 6 : Integer.MIN_VALUE;
    }
}
