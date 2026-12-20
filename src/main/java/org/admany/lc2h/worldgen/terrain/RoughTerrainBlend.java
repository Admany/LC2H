package org.admany.lc2h.worldgen.terrain;

public final class RoughTerrainBlend {
    private RoughTerrainBlend() { }

    public static int lowerByShift(int naturalHeight, int minHeight, int maxShift, double shift) {
        if (naturalHeight <= minHeight || maxShift <= 0 || !Double.isFinite(shift) || shift <= 0) return naturalHeight;
        long amount = Math.min(maxShift, Math.round(shift));
        return (int) Math.max(minHeight, (long) naturalHeight - amount);
    }

    public static int lower(int naturalHeight, int minHeight, int cityFloor, int maxShift, double weight) {
        if (naturalHeight <= minHeight || naturalHeight <= cityFloor || maxShift <= 0
            || !Double.isFinite(weight) || weight <= 0.0D) return naturalHeight;
        long available = Math.min((long) naturalHeight - cityFloor, maxShift);
        long shift = Math.round(available * Math.min(1.0D, weight));
        return (int) Math.max(minHeight, (long) naturalHeight - shift);
    }

    public static double interpolate(int blockX, int blockZ, double p00, double p10, double p01, double p11) {
        double x = Math.floorMod(blockX, 64) / 64.0D;
        double z = Math.floorMod(blockZ, 64) / 64.0D;
        double north = p00 + (p10 - p00) * x;
        double south = p01 + (p11 - p01) * x;
        return north + (south - north) * z;
    }
}
