package org.admany.lc2h.util.cache;

import java.util.concurrent.atomic.AtomicLong;

public final class CachePruneGate {
    private final long intervalMs;
    private final AtomicLong next;

    public CachePruneGate(long intervalMs) {
        this(intervalMs, System.currentTimeMillis());
    }

    CachePruneGate(long intervalMs, long now) {
        this.intervalMs = Math.max(1, intervalMs);
        next = new AtomicLong(now + this.intervalMs);
    }

    public boolean tryAcquire(long now) {
        long deadline = next.get();
        return now >= deadline && next.compareAndSet(deadline, now + intervalMs);
    }
}
