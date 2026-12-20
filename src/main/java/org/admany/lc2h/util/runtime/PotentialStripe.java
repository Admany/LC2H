package org.admany.lc2h.util.runtime;

import it.unimi.dsi.fastutil.longs.Long2FloatLinkedOpenHashMap;

public final class PotentialStripe {
    private final Long2FloatLinkedOpenHashMap values = new Long2FloatLinkedOpenHashMap();
    private final int maxEntries;

    public PotentialStripe(int maxEntries) {
        this.maxEntries = maxEntries;
        values.defaultReturnValue(Float.NaN);
    }

    public synchronized float get(long key) {
        return values.getAndMoveToLast(key);
    }

    public synchronized float putIfAbsent(long key, float value) {
        float existing = values.getAndMoveToLast(key);
        if (!Float.isNaN(existing)) {
            return existing;
        }
        values.putAndMoveToLast(key, value);
        while (values.size() > maxEntries) {
            values.removeFirstFloat();
        }
        return value;
    }
}
