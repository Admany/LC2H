package org.admany.lc2h.worldgen.terrain;

import java.util.function.IntBinaryOperator;

final class RegionIntMemo {
    private final int originX;
    private final int originZ;
    private final int side;
    private final int[] values;
    private final boolean[] sampled;
    private final IntBinaryOperator sampler;

    RegionIntMemo(int originX, int originZ, int side, IntBinaryOperator sampler) {
        if (side <= 0) throw new IllegalArgumentException("side must be positive");
        this.originX = originX;
        this.originZ = originZ;
        this.side = side;
        this.values = new int[Math.multiplyExact(side, side)];
        this.sampled = new boolean[values.length];
        this.sampler = java.util.Objects.requireNonNull(sampler);
    }

    int get(int x, int z) {
        long localX = (long) x - originX;
        long localZ = (long) z - originZ;
        if (localX < 0 || localZ < 0 || localX >= side || localZ >= side) {
            return sampler.applyAsInt(x, z);
        }
        int index = (int) localZ * side + (int) localX;
        if (!sampled[index]) {
            values[index] = sampler.applyAsInt(x, z);
            sampled[index] = true;
        }
        return values[index];
    }

    int getOrDefault(int x, int z, int fallback) {
        try {
            return get(x, z);
        } catch (RuntimeException failure) {
            return fallback;
        }
    }
}
