package org.admany.lc2h.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistantWorldgenRegionsTest {
    private static final String REGION =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.mimicObject.DhLitWorldGenRegion";

    @Test
    void acceptsTheLoaderRegionClasses() {
        assertTrue(DistantWorldgenRegions.isRegionClassName(REGION));
        assertTrue(DistantWorldgenRegions.isRegionClassName(REGION + "_forge"));
        assertTrue(DistantWorldgenRegions.isRegionClassName(REGION + "_neoforge"));
    }

    @Test
    void doesNotTreatVanillaOrDhServiceObjectsAsDistantGeneration() {
        assertFalse(DistantWorldgenRegions.isRegion(null));
        assertFalse(DistantWorldgenRegions.isRegion(new Object()));
        assertFalse(DistantWorldgenRegions.isRegionClassName("net.minecraft.server.level.WorldGenRegion"));
        assertFalse(DistantWorldgenRegions.isRegionClassName(REGION + "Extra"));
        assertFalse(DistantWorldgenRegions.isRegionClassName("DH-World Gen Thread[0]"));
    }
}
