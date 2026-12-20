package org.admany.lc2h.worldgen.terrain;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CityEdgeDistancesTest {
    @Test
    void matchesSquareSearchBitForBit() {
        Random random = new Random(123456789);
        for (int side : new int[]{1, 3, 16, 40, 64}) {
            for (double density : new double[]{0, 0.01, 0.2, 1}) {
                boolean[] locked = new boolean[side * side];
                for (int i = 0; i < locked.length; i++) locked[i] = random.nextDouble() < density;
                for (int width : new int[]{0, 1, 16, 22, 23, 32, 80, 320}) {
                    float[] reference = reference(locked, side, width);
                    float[] actual = CityEdgeDistances.calculate(locked, side, width);
                    for (int i = 0; i < actual.length; i++) {
                        assertEquals(Float.floatToRawIntBits(reference[i]), Float.floatToRawIntBits(actual[i]),
                            "side=" + side + " width=" + width + " cell=" + i);
                    }
                }
            }
        }
    }

    @Test
    void respectsInclusiveRadiusAndDoesNotWrapRows() {
        boolean[] locked = new boolean[81];
        locked[0] = true;
        float[] result = CityEdgeDistances.calculate(locked, 9, 80);
        assertEquals(80, result[4 * 9 + 3]);
        assertEquals(Float.POSITIVE_INFINITY, result[5 * 9 + 3]);
        assertEquals(Float.POSITIVE_INFINITY, result[8]);
    }

    @Test
    void sparseRowsAndEnvelopeTiesMatchReference() {
        Random random = new Random(0x4330);
        for (int run = 0; run < 120; run++) {
            int side = 2 + random.nextInt(26);
            boolean[] cells = new boolean[side * side];
            for (int i = 0; i < 1 + run % 12; i++) cells[random.nextInt(cells.length)] = true;
            int width = run % 3 == 0 ? 0 : 16 * side;
            assertArrayEquals(reference(cells, side, width), CityEdgeDistances.calculate(cells, side, width));
        }
    }

    @Test
    void rejectsMalformedInputs() {
        assertThrows(IllegalArgumentException.class, () -> CityEdgeDistances.calculate(new boolean[3], 2, 80));
        assertThrows(IllegalArgumentException.class, () -> CityEdgeDistances.calculate(new boolean[4], 2, -1));
    }

    static float[] reference(boolean[] locked, int side, int width) {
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
                        if (candidate <= width + 1.0E-4F) {
                            distance[z * side + x] = Math.min(distance[z * side + x], candidate);
                        }
                    }
                }
            }
        }
        return distance;
    }
}
