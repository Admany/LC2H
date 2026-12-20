package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.config.StreetGenerationMode;

import java.util.Locale;

public final class LostCitiesStreetModePolicy {
    private static final StreetGenerationMode DEFAULT_MODE = StreetGenerationMode.HIERARCHICAL_GRID_V1;
    private static final String CHAOS_Z_PACK_FLAT_PROFILE = "aaaaaaaaz15Flat";
    private static final String CHAOS_Z_PACK_PREFIX = "Azzz";
    private static volatile StreetGenerationMode configuredMode = DEFAULT_MODE;

    private LostCitiesStreetModePolicy() {
    }

    public static StreetGenerationMode resolve(StreetGenerationMode upstreamMode) {
        StreetGenerationMode selected = configuredMode;
        return selected != null ? selected : (upstreamMode != null ? upstreamMode : DEFAULT_MODE);
    }

    public static StreetGenerationMode resolve(StreetGenerationMode upstreamMode, String profileName) {
        if (requiresLegacyMode(profileName)) {
            return StreetGenerationMode.LEGACY;
        }
        return resolve(upstreamMode);
    }

    public static boolean requiresLegacyMode(String profileName) {
        if (profileName == null) {
            return false;
        }
        String normalized = profileName.trim();
        return normalized.equalsIgnoreCase(CHAOS_Z_PACK_FLAT_PROFILE)
            || normalized.regionMatches(true, 0, CHAOS_Z_PACK_PREFIX, 0, CHAOS_Z_PACK_PREFIX.length());
    }

    public static StreetGenerationMode configuredMode() {
        StreetGenerationMode selected = configuredMode;
        return selected != null ? selected : DEFAULT_MODE;
    }

    public static void setConfiguredMode(String rawMode) {
        configuredMode = parse(rawMode);
    }

    public static String normalizeValue(String rawMode) {
        return parse(rawMode).name();
    }

    public static String modeName() {
        return configuredMode().name();
    }

    private static StreetGenerationMode parse(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return DEFAULT_MODE;
        }
        String normalized = rawMode.trim().toUpperCase(Locale.ROOT);
        try {
            return StreetGenerationMode.valueOf(normalized);
        } catch (IllegalArgumentException ignored) {
            return DEFAULT_MODE;
        }
    }
}
