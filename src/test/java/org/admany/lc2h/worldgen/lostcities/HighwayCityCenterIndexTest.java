package org.admany.lc2h.worldgen.lostcities;

import org.junit.jupiter.api.Test;
import java.util.Random;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class HighwayCityCenterIndexTest {
    @Test
    void matchesOriginalDrawsAndFloatAccumulation() {
        for (double chance : new double[]{0, 0.01, 0.2, 1}) {
            for (int[] radii : new int[][]{{0, 0}, {20, 80}, {50, 200}, {80, 81}}) {
                HighwayCityCenterIndex index = new HighwayCityCenterIndex(chance, radii[0], radii[1]);
                for (int x = -36; x <= 36; x += 3) {
                    for (int z = -35; z <= 35; z += 5) {
                        assertEquals(Float.floatToRawIntBits(reference(x, z, chance, radii[0], radii[1])),
                            Float.floatToRawIntBits(index.overlap(x, z)));
                    }
                }
            }
        }
    }

    @Test
    void concurrentEvictionKeepsResultsExactAndBounded() {
        HighwayCityCenterIndex index = new HighwayCityCenterIndex(0.2, 50, 200, 4);
        IntStream.range(0, 2000).parallel().forEach(i -> {
            int x = i * 7 - 7000;
            int z = i * 3 - 3000;
            assertEquals(Float.floatToRawIntBits(reference(x, z, 0.2, 50, 200)),
                Float.floatToRawIntBits(index.overlap(x, z)));
        });
        assertTrue(index.tileCount() <= 4);
    }

    @Test
    void profilesDoNotShareCenterData() {
        HighwayCityCenterIndex empty = new HighwayCityCenterIndex(0, 50, 200);
        HighwayCityCenterIndex full = new HighwayCityCenterIndex(1, 50, 200);
        assertEquals(0, empty.overlap(0, 0));
        assertTrue(full.overlap(0, 0) > 0);
    }

    private static float reference(int x, int z, double chance, int min, int max) {
        float sum = 0;
        int offset = (max + 15) / 16;
        for (int cx = x - offset; cx <= x + offset; cx++) {
            for (int cz = z - offset; cz <= z + offset; cz++) {
                if (new Random((long) cz * 797003437L + (long) cx * 295075153L).nextDouble() >= chance) continue;
                float radius = min + new Random((long) cz * 100001653L + (long) cx * 295075153L)
                    .nextInt(Math.max(1, max - min));
                double dx = (double) (cx - x) * 16;
                double dz = (double) (cz - z) * 16;
                double distance = dx * dx + dz * dz;
                if (distance < radius * radius) sum += (float) ((radius - Math.sqrt(distance)) / radius);
            }
        }
        return sum;
    }
}
