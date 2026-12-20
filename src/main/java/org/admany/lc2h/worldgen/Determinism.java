package org.admany.lc2h.worldgen;

import java.util.concurrent.atomic.AtomicLong;

public final class Determinism {
    public static final boolean ON = !"false".equalsIgnoreCase(System.getProperty("lc2h.deterministic", "true"));
    private static final AtomicLong BUILDER_FALLBACKS = new AtomicLong();
    private static final AtomicLong BLOCKING_REGIONS = new AtomicLong();
    private static final AtomicLong INLINE_REGIONS = new AtomicLong();

    private Determinism() {
    }

    public static boolean builderThread() {
        String name = Thread.currentThread().getName();
        return name.startsWith("lc2h-shift-builder") || name.startsWith("lc2h-role-builder");
    }

    public static void builderFallback() {
        BUILDER_FALLBACKS.incrementAndGet();
    }

    public static void blockingRegion() {
        BLOCKING_REGIONS.incrementAndGet();
    }

    public static void inlineRegion() {
        INLINE_REGIONS.incrementAndGet();
    }

    public static String diagnostics() {
        return "on=" + ON + ", builderFallbacks=" + BUILDER_FALLBACKS.get() + ", blockingRegions="
            + BLOCKING_REGIONS.get() + ", inlineRegions=" + INLINE_REGIONS.get();
    }
}
