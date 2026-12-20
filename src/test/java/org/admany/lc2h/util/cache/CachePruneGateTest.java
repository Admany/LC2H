package org.admany.lc2h.util.cache;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CachePruneGateTest {
    @Test
    void scansAreTimeBoundedRatherThanAccessBounded() {
        CachePruneGate gate = new CachePruneGate(30_000, 100);
        for (int i = 0; i < 100_000; i++) assertFalse(gate.tryAcquire(200));
        assertTrue(gate.tryAcquire(30_100));
        assertFalse(gate.tryAcquire(30_100));
        assertTrue(gate.tryAcquire(60_100));
    }

    @Test
    void concurrentCallersShareOneScan() {
        CachePruneGate gate = new CachePruneGate(30_000, 100);
        AtomicInteger winners = new AtomicInteger();
        IntStream.range(0, 10_000).parallel().forEach(i -> {
            if (gate.tryAcquire(30_100)) winners.incrementAndGet();
        });
        assertEquals(1, winners.get());
    }

    @Test
    void backwardClockDoesNotTriggerRepeatedScans() {
        CachePruneGate gate = new CachePruneGate(100, 1000);
        assertFalse(gate.tryAcquire(100));
        assertTrue(gate.tryAcquire(1100));
    }
}
