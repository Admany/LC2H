package org.admany.lc2h.compat;

public final class DistantWorldgenRegions {
    private static final ClassValue<Boolean> TYPES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                if (isRegionClassName(current.getName())) {
                    return true;
                }
            }
            return false;
        }
    };

    private DistantWorldgenRegions() {
    }

    public static boolean isRegion(Object region) {
        return region != null && TYPES.get(region.getClass());
    }

    static boolean isRegionClassName(String name) {
        String base = "com.seibel.distanthorizons.common.wrappers.worldGeneration.mimicObject.DhLitWorldGenRegion";
        return base.equals(name) || (base + "_forge").equals(name) || (base + "_neoforge").equals(name);
    }
}
