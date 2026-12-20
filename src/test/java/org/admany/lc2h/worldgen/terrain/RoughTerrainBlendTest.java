package org.admany.lc2h.worldgen.terrain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoughTerrainBlendTest {
    @Test void neverRaisesTerrainOrChangesWaterBelowTheFloor() {
        assertEquals(60, RoughTerrainBlend.lower(60, -64, 71, 96, 1));
        assertEquals(71, RoughTerrainBlend.lower(150, -64, 71, 96, 1));
        assertEquals(204, RoughTerrainBlend.lower(300, -64, 71, 96, 1));
        assertEquals(110, RoughTerrainBlend.lower(150, -64, 71, 96, 0.5));
    }

    @Test void invalidValuesLeaveTerrainAlone() {
        for (double weight : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1, 0}) {
            assertEquals(150, RoughTerrainBlend.lower(150, -64, 71, 96, weight));
        }
        assertEquals(Integer.MIN_VALUE, RoughTerrainBlend.lower(Integer.MIN_VALUE, -64, 71, 96, 1));
        assertEquals(150, RoughTerrainBlend.lower(150, -64, 71, 0, 1));
        assertEquals(71, RoughTerrainBlend.lower(150, -64, 71, 96, 2));
    }

    @Test void shiftIsBoundedAndDoesNotOverflow() {
        assertEquals(138, RoughTerrainBlend.lowerByShift(150, -64, 96, 11.9));
        assertEquals(-64, RoughTerrainBlend.lowerByShift(-60, -64, 96, 20));
        assertEquals(Integer.MIN_VALUE, RoughTerrainBlend.lowerByShift(Integer.MIN_VALUE, -64, 96, 20));
        assertEquals(54, RoughTerrainBlend.lowerByShift(150, -64, 96, 999));
    }

    @Test void coarseGridIsContinuousAcrossPositiveAndNegativeBorders() {
        assertEquals(2, RoughTerrainBlend.interpolate(0, 0, 2, 4, 6, 8));
        assertEquals(5, RoughTerrainBlend.interpolate(32, 32, 2, 4, 6, 8));
        assertEquals(5, RoughTerrainBlend.interpolate(-32, -32, 2, 4, 6, 8));
        double before = RoughTerrainBlend.interpolate(63, 20, 0, 1, 0, 1);
        double after = RoughTerrainBlend.interpolate(64, 20, 1, 2, 1, 2);
        assertEquals(1.0 / 64, after - before, 1e-12);
    }
}
