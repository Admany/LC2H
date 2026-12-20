package org.admany.lc2h.worldgen.terrain;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public interface CityDensityTransform {
    boolean lc2h$isDensityTransformActive();

    double lc2h$verticalDensityShift(int blockX, int blockZ);

    default boolean lc2h$isNativeShiftModelable() {
        return false;
    }

    default ResourceKey<Level> lc2h$dimension() {
        return null;
    }
}
