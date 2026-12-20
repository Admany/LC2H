package org.admany.lc2h.worldgen.terrain;

import java.util.Arrays;
import java.util.Random;

public final class CityEdgeDistanceBenchmark {
    private static volatile long sink;

    public static void main(String[] args) {
        for (int width : new int[]{36, 80, 320}) {
            for (double density : new double[]{0.01, 0.2}) {
                int side = 64;
                boolean[] locked = new boolean[side * side];
                Random random = new Random(123456789);
                for (int i = 0; i < locked.length; i++) locked[i] = random.nextDouble() < density;
                float[] expected = reference(locked, side, width);
                float[] actual = CityEdgeDistances.calculate(locked, side, width);
                for (int i = 0; i < actual.length; i++) {
                    if (Float.floatToRawIntBits(actual[i]) != Float.floatToRawIntBits(expected[i])) {
                        throw new AssertionError("Distance parity: " + i);
                    }
                }
                for (int i = 0; i < 5; i++) {
                    run(locked, side, width, false);
                    run(locked, side, width, true);
                }
                long[] before = new long[9];
                long[] after = new long[9];
                for (int i = 0; i < 9; i++) {
                    before[i] = run(locked, side, width, false);
                    after[i] = run(locked, side, width, true);
                }
                Arrays.sort(before);
                Arrays.sort(after);
                System.out.printf("side=%d width=%d density=%.2f before=%.3fms after=%.3fms speedup=%.2fx checksum=%d%n",
                    side, width, density, before[4] / 1e6, after[4] / 1e6, (double) before[4] / after[4], sink);
            }
        }
    }

    private static long run(boolean[] locked, int side, int width, boolean indexed) {
        long start = System.nanoTime();
        float[] result = indexed ? CityEdgeDistances.calculate(locked, side, width) : reference(locked, side, width);
        long time = System.nanoTime() - start;
        long sum = 0;
        for (float value : result) sum += Float.floatToRawIntBits(value);
        sink = sum;
        return time;
    }

    private static float[] reference(boolean[] locked, int side, int width) {
        float[] distance = new float[locked.length];
        Arrays.fill(distance, Float.POSITIVE_INFINITY);
        int radius = Math.max(1, (int) Math.ceil(width / 16.0D));
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                if (locked[z * side + x]) {
                    distance[z * side + x] = 0;
                    continue;
                }
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        int nx = x + dx;
                        int nz = z + dz;
                        if (nx < 0 || nz < 0 || nx >= side || nz >= side || !locked[nz * side + nx]) continue;
                        float candidate = (float) (16.0D * Math.hypot(dx, dz));
                        if (candidate <= width + 1.0E-4F) distance[z * side + x] = Math.min(distance[z * side + x], candidate);
                    }
                }
            }
        }
        return distance;
    }
}
