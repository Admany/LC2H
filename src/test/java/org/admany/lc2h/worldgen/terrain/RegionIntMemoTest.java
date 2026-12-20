package org.admany.lc2h.worldgen.terrain;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class RegionIntMemoTest {
    @Test
    void keepsExactValuesIncludingNegativeCityResults() {
        AtomicInteger calls = new AtomicInteger();
        RegionIntMemo memo = new RegionIntMemo(-32, -48, 40, (x, z) -> {
            calls.incrementAndGet();
            return (x + z) % 3 == 0 ? Integer.MIN_VALUE : x * 17 + z;
        });
        for (int pass = 0; pass < 8; pass++) {
            for (int z = -48; z < -8; z++) {
                for (int x = -32; x < 8; x++) {
                    assertEquals((x + z) % 3 == 0 ? Integer.MIN_VALUE : x * 17 + z, memo.get(x, z));
                }
            }
        }
        assertEquals(1600, calls.get());
    }

    @Test
    void doesNotWrapOutsideCoordinatesIntoTheGrid() {
        RegionIntMemo memo = new RegionIntMemo(Integer.MIN_VALUE, -10, 2, (x, z) -> x ^ z);
        assertEquals(Integer.MAX_VALUE ^ -10, memo.get(Integer.MAX_VALUE, -10));
        assertEquals(Integer.MIN_VALUE ^ -11, memo.get(Integer.MIN_VALUE, -11));
    }

    @Test
    void failedSamplesAreRetried() {
        AtomicInteger calls = new AtomicInteger();
        RegionIntMemo memo = new RegionIntMemo(0, 0, 1, (x, z) -> {
            if (calls.incrementAndGet() == 1) throw new IllegalStateException();
            return 71;
        });
        assertEquals(Integer.MIN_VALUE, memo.getOrDefault(0, 0, Integer.MIN_VALUE));
        assertEquals(71, memo.get(0, 0));
        assertEquals(71, memo.get(0, 0));
        assertEquals(2, calls.get());
    }

    @Test
    void rejectsInvalidSizes() {
        assertThrows(IllegalArgumentException.class, () -> new RegionIntMemo(0, 0, 0, (x, z) -> 0));
        assertThrows(ArithmeticException.class, () -> new RegionIntMemo(0, 0, 50000, (x, z) -> 0));
    }
}
