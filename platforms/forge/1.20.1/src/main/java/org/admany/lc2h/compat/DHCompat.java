package org.admany.lc2h.compat;

import net.minecraftforge.fml.ModList;
import org.admany.lc2h.LC2H;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class DHCompat {
    private static final String DH_WORLDGEN_CLASS =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.BatchGenerationEnvironment_forge";
    private static volatile boolean loaded;
    private static final AtomicBoolean markerFailureLogged = new AtomicBoolean();
    private static volatile boolean markerResolved;
    private static volatile MethodHandle worldgenThreadMarker;
    private static final AtomicLong distantWorldgenCalls = new AtomicLong();
    private static final AtomicLong distantLootSkips = new AtomicLong();

    private static final LongAdder imposterCacheHits = new LongAdder();
    private static final AtomicLong imposterCacheMisses = new AtomicLong();

    private DHCompat() {
    }

    public static void init() {
        loaded = ModList.get().isLoaded("distanthorizons");
        if (loaded) {
            LC2H.LOGGER.info("Distant Horizons detected; LC2H leaves DH's native distant generator active");
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static boolean isDistantWorldgen(Object region) {
        if (loaded && DistantWorldgenRegions.isRegion(region)) {
            distantWorldgenCalls.incrementAndGet();
            return true;
        }
        return isDistantWorldgenThread();
    }

    public static boolean isDistantWorldgenThread() {
        if (!loaded) {
            return false;
        }
        try {
            MethodHandle marker = resolveWorldgenThreadMarker();
            if (marker == null) {
                return false;
            }
            boolean active = (boolean) marker.invokeExact();
            if (active) {
                distantWorldgenCalls.incrementAndGet();
            }
            return active;
        } catch (Throwable failure) {
            if (markerFailureLogged.compareAndSet(false, true)) {
                LC2H.LOGGER.warn("Distant Horizons worldgen marker unavailable; LC2H will avoid changing DH generation ownership: {}",
                    failure.toString());
            }
            return false;
        }
    }

    private static MethodHandle resolveWorldgenThreadMarker() {
        if (!markerResolved) {
            synchronized (DHCompat.class) {
                if (!markerResolved) {
                    try {
                        Class<?> markerClass = Class.forName(
                            DH_WORLDGEN_CLASS, false, DHCompat.class.getClassLoader());
                        worldgenThreadMarker = MethodHandles.publicLookup().findStatic(
                            markerClass,
                            "isThisDhWorldGenThread",
                            MethodType.methodType(boolean.class));
                    } catch (ClassNotFoundException ignored) {
                        worldgenThreadMarker = null;
                    } catch (Throwable failure) {
                        if (markerFailureLogged.compareAndSet(false, true)) {
                            LC2H.LOGGER.warn("Distant Horizons worldgen marker unavailable; LC2H will avoid changing DH generation ownership: {}",
                                failure.toString());
                        }
                    } finally {
                        markerResolved = true;
                    }
                }
            }
        }
        return worldgenThreadMarker;
    }

    public static void recordDistantLootSkip() {
        distantLootSkips.incrementAndGet();
    }

    public static void recordImposterCacheHit() {
        imposterCacheHits.increment();
    }

    public static void recordImposterCacheMiss() {
        imposterCacheMisses.incrementAndGet();
    }

    public static String diagnostics() {
        return "loaded=" + loaded
            + ", markerResolved=" + markerResolved
            + ", markerAvailable=" + (worldgenThreadMarker != null)
            + ", distantWorldgenCalls=" + distantWorldgenCalls.get()
            + ", distantLootSkips=" + distantLootSkips.get()
            + ", imposterCacheHits=" + imposterCacheHits.sum()
            + ", imposterCacheMisses=" + imposterCacheMisses.get()
            + ", " + DhRoughTerrainPreview.diagnostics()
            + ", " + org.admany.lc2h.compat.preview.DhStructurePreview.diagnostics()
            + ", " + org.admany.lc2h.compat.seedgen.SeedGenerationCompat.diagnostics();
    }
}
