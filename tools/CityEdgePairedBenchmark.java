package org.admany.lc2h.worldgen.terrain;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

public final class CityEdgePairedBenchmark {
    private static volatile long sink;

    public static void main(String[] args) throws Throwable {
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()}, null)) {
            MethodHandle previous = MethodHandles.publicLookup().unreflect(loader
                .loadClass("org.admany.lc2h.worldgen.terrain.CityEdgeDistances")
                .getMethod("calculate", boolean[].class, int.class, int.class));
            for (int side : new int[]{64, 128}) {
                for (int width : new int[]{36, 80, 320}) {
                    for (double density : new double[]{0.01, 0.2}) {
                        boolean[] cells = new boolean[side * side];
                        Random random = new Random(4330);
                        for (int i = 0; i < cells.length; i++) cells[i] = random.nextDouble() < density;
                        float[] expected = (float[]) previous.invokeExact(cells, side, width);
                        float[] actual = CityEdgeDistances.calculate(cells, side, width);
                        if (!Arrays.equals(expected, actual)) throw new AssertionError("Parity mismatch");
                        for (int i = 0; i < 500; i++) {
                            measure(previous, cells, side, width, false);
                            measure(previous, cells, side, width, true);
                        }
                        long[] before = new long[41];
                        long[] after = new long[41];
                        for (int i = 0; i < before.length; i++) {
                            if ((i & 1) == 0) {
                                before[i] = measure(previous, cells, side, width, false);
                                after[i] = measure(previous, cells, side, width, true);
                            } else {
                                after[i] = measure(previous, cells, side, width, true);
                                before[i] = measure(previous, cells, side, width, false);
                            }
                        }
                        Arrays.sort(before);
                        Arrays.sort(after);
                        System.out.printf("side=%d width=%d density=%.2f previous=%.3fms candidate=%.3fms reduction=%.2f%% parity=passed%n",
                            side, width, density, before[20] / 1e6, after[20] / 1e6,
                            100.0 * (before[20] - after[20]) / before[20]);
                    }
                }
            }
        }
    }

    private static long measure(MethodHandle previous, boolean[] cells, int side, int width, boolean optimized) throws Throwable {
        long start = System.nanoTime();
        float[] result = optimized ? CityEdgeDistances.calculate(cells, side, width)
            : (float[]) previous.invokeExact(cells, side, width);
        long elapsed = System.nanoTime() - start;
        long sum = 0;
        for (float value : result) sum += Float.floatToRawIntBits(value);
        sink = sum;
        return elapsed;
    }
}
