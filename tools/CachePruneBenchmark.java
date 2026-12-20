package org.admany.lc2h.util.cache;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class CachePruneBenchmark {
    private static volatile long sink;

    public static void main(String[] args) {
        ConcurrentHashMap<Integer, Long> entries = new ConcurrentHashMap<>();
        for (int i = 0; i < 32_768; i++) entries.put(i, 100L);
        for (int i = 0; i < 3; i++) {
            run(entries, false);
            run(entries, true);
        }
        long[] before = new long[7];
        long[] after = new long[7];
        for (int i = 0; i < 7; i++) {
            before[i] = run(entries, false);
            after[i] = run(entries, true);
        }
        Arrays.sort(before);
        Arrays.sort(after);
        System.out.printf("entries=32768 accesses=262144 accessPruning=%.3fms timePruning=%.3fms checksum=%d%n",
            before[3] / 1e6, after[3] / 1e6, sink);
    }

    private static long run(ConcurrentHashMap<Integer, Long> entries, boolean gated) {
        AtomicInteger operations = new AtomicInteger();
        CachePruneGate gate = new CachePruneGate(30_000, 100);
        long checksum = 0;
        long start = System.nanoTime();
        for (int i = 0; i < 262_144; i++) {
            int now = 100 + i / 10;
            checksum += entries.get(i & 32767);
            boolean prune;
            if (gated) prune = gate.tryAcquire(now);
            else {
                prune = operations.incrementAndGet() >= 512;
                if (prune) operations.set(0);
            }
            if (prune) {
                for (var entry : entries.entrySet()) {
                    if (now - entry.getValue() > 600_000) entries.remove(entry.getKey(), entry.getValue());
                }
            }
        }
        long elapsed = System.nanoTime() - start;
        if (checksum != 26_214_400L) throw new AssertionError("Cache result changed");
        sink = checksum;
        return elapsed;
    }
}
