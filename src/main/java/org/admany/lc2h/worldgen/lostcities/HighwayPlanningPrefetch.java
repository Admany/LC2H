package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.config.HighwayGenerationMode;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.highway.HighwayPlanningService;

public final class HighwayPlanningPrefetch {
    private static final boolean ENABLED =
        Boolean.parseBoolean(System.getProperty("lc2h.highway.prefetch", "true"));

    private HighwayPlanningPrefetch() {
    }

    public static void request(IDimensionInfo provider, int chunkX, int chunkZ) {
        if (!ENABLED || provider == null) {
            return;
        }
        try {
            if (provider.getHighwayGenerationMode() != HighwayGenerationMode.INTERCITY_NETWORK_V1) {
                return;
            }
            HighwayPlanningService service = provider.getHighwayPlanningService();
            if (service != null) {
                service.prepare(chunkX, chunkZ);
            }
        } catch (Throwable ignored) {
        }
    }
}
