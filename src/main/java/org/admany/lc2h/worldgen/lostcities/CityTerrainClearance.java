package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.world.level.chunk.ChunkAccess;

public final class CityTerrainClearance {
    private CityTerrainClearance() {
    }

    public static int clear(IDimensionInfo provider, ChunkAccess chunk) {
        return 0;
    }

    public static String diagnostics() {
        return "retired=true legacyConfigIgnored=true chunks=0 columns=0 blocks=0";
    }
}
