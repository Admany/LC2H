package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.worldgen.ChunkDriver;
import org.apache.logging.log4j.LogManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

public interface SectionCacheAirSkip {
    boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("lc2h.lc.airSkip", "true"));

    int lc2h$airRunStart(int localX, int localZ, int y, int floor);

    final class Access {
        private Access() {
        }

        private static final MethodHandle CACHE_GETTER = resolve();

        private static MethodHandle resolve() {
            try {
                MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(ChunkDriver.class, MethodHandles.lookup());
                Class<?> cacheClass = Class.forName("mcjty.lostcities.worldgen.ChunkDriver$SectionCache", false,
                    ChunkDriver.class.getClassLoader());
                return lookup.findGetter(ChunkDriver.class, "cache", cacheClass)
                    .asType(java.lang.invoke.MethodType.methodType(Object.class, ChunkDriver.class));
            } catch (ReflectiveOperationException | RuntimeException e) {
                LogManager.getLogger("LC2H").warn("[LC2H] Lost Cities air skip unavailable: {}", e.toString());
                return null;
            }
        }

        public static int start(ChunkDriver driver, int localX, int y, int localZ, int floor) {
            if (!ENABLED || CACHE_GETTER == null || y <= floor) {
                return y;
            }
            try {
                Object cache = CACHE_GETTER.invokeExact(driver);
                if (cache instanceof SectionCacheAirSkip skip) {
                    return skip.lc2h$airRunStart(localX & 15, localZ & 15, y, floor);
                }
            } catch (Throwable ignored) {
            }
            return y;
        }
    }
}
