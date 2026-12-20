package org.admany.lc2h.worldgen.terrain;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class HighwayLevelIndexTest {
    @Test
    void inclusiveOverlapsAndGapsMatchLinearQueries() {
        Random random = new Random(123456789);
        for (int run = 0; run < 50; run++) {
            List<HighwayLevelIndex.Interval> intervals = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                int start = random.nextInt(200) - 100;
                intervals.add(new HighwayLevelIndex.Interval(start, start + random.nextInt(40), random.nextInt(5)));
            }
            HighwayLevelIndex index = new HighwayLevelIndex(intervals);
            for (int x = -150; x <= 150; x++) {
                int level = -1;
                for (HighwayLevelIndex.Interval interval : intervals) {
                    if (x >= interval.min() && x <= interval.max()) {
                        level = level < 0 ? interval.level() : Math.min(level, interval.level());
                    }
                }
                assertEquals(level, index.levelAt(x));
            }
        }
    }

    @Test
    void integerEndpointsAndEmptyRoutesAreSafe() {
        HighwayLevelIndex index = new HighwayLevelIndex(List.of(
            new HighwayLevelIndex.Interval(Integer.MIN_VALUE, Integer.MIN_VALUE, 2),
            new HighwayLevelIndex.Interval(Integer.MAX_VALUE, Integer.MAX_VALUE, 3)));
        assertEquals(2, index.levelAt(Integer.MIN_VALUE));
        assertEquals(-1, index.levelAt(0));
        assertEquals(3, index.levelAt(Integer.MAX_VALUE));
        assertEquals(-1, new HighwayLevelIndex(List.of()).levelAt(0));
    }
}
