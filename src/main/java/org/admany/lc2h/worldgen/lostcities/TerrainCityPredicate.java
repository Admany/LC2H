package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.City;
import java.util.concurrent.atomic.AtomicLong;

public final class TerrainCityPredicate {
    @FunctionalInterface public interface Query {
        boolean test(ChunkCoord coord, IDimensionInfo provider, LostCityProfile profile);
    }
    private static volatile Query query;
    private static final AtomicLong CALLS = new AtomicLong();
    private static final AtomicLong AUDITS = new AtomicLong();
    private static final AtomicLong MISMATCHES = new AtomicLong();

    private TerrainCityPredicate() { }

    public static void register(Query implementation) { query = implementation; }

    public static boolean test(ChunkCoord coord, IDimensionInfo provider, LostCityProfile profile) {
        Query current = query;
        if (current == null) return City.getCityFactor(coord, provider, profile) > profile.CITY_THRESHOLD;
        boolean result;
        try {
            result = current.test(coord, provider, profile);
        } catch (RuntimeException | LinkageError failure) {
            return City.getCityFactor(coord, provider, profile) > profile.CITY_THRESHOLD;
        }
        if ((CALLS.getAndIncrement() & 1023) == 0) {
            boolean exact = City.getCityFactor(coord, provider, profile) > profile.CITY_THRESHOLD;
            AUDITS.incrementAndGet();
            if (result != exact) {
                MISMATCHES.incrementAndGet();
                query = null;
                return exact;
            }
        }
        return result;
    }

    public static String diagnostics() {
        return "cityPredicateActive=" + (query != null) + ", cityPredicateCalls=" + CALLS.get()
            + ", cityPredicateAudits=" + AUDITS.get() + ", cityPredicateMismatches=" + MISMATCHES.get();
    }

    public static String probe(IDimensionInfo provider) {
        LostCityProfile profile = provider.getProfile();
        int checked = 0;
        for (int z = -4; z < 4; z++) {
            for (int x = -4; x < 4; x++) {
                ChunkCoord coord = new ChunkCoord(provider.getType(), x * 7, z * 7);
                boolean optimized = test(coord, provider, profile);
                boolean exact = City.getCityFactor(coord, provider, profile) > profile.CITY_THRESHOLD;
                if (optimized != exact) {
                    query = null;
                    MISMATCHES.incrementAndGet();
                    throw new IllegalStateException("City predicate mismatch at " + coord);
                }
                checked++;
            }
        }
        return "CITY_PREDICATE_PROBE_PASS samples=" + checked + " " + diagnostics();
    }
}
