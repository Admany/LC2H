package org.admany.lc2h.compat.seedgen;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.admany.lc2h.worldgen.lostcities.CityStructureProtection;

public final class SeedStructureFilter {
    private static final LongAdder REJECTED = new LongAdder();
    private static final ClassValue<Method[]> BOUNDS = new ClassValue<>() {
        @Override protected Method[] computeValue(Class<?> type) {
            try { return new Method[]{type.getMethod("minX"), type.getMethod("minZ"), type.getMethod("maxX"), type.getMethod("maxZ")}; }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };
    private SeedStructureFilter() { }
    public static net.minecraft.world.level.levelgen.structure.StructureStart filterStart(
            net.minecraft.world.level.levelgen.structure.StructureStart start) {
        var level = SeedGenerationCompat.currentLevel();
        if (level == null || start == null || !start.isValid()) return start;
        var provider = org.admany.lc2h.util.server.DimensionInfoAccessor.getForLevel(level);
        var decision = CityStructureProtection.inspectStructureBox(provider, level.dimension(), start.getBoundingBox(),
            org.admany.lc2h.config.ConfigManager.CITY_STRUCTURE_REJECTION_BUFFER_CHUNKS);
        if (!decision.reject()) return start;
        REJECTED.increment();
        return net.minecraft.world.level.levelgen.structure.StructureStart.INVALID_START;
    }
    public static void filter(List<?> placements) {
        var level = SeedGenerationCompat.currentLevel();
        if (level == null || placements == null || placements.isEmpty()) return;
        var provider = org.admany.lc2h.util.server.DimensionInfoAccessor.getForLevel(level);
        if (provider == null) return;
        placements.removeIf(placement -> {
            try {
                Method[] bounds = BOUNDS.get(placement.getClass());
                BoundingBox box = new BoundingBox((int) bounds[0].invoke(placement), level.getMinBuildHeight(),
                    (int) bounds[1].invoke(placement), (int) bounds[2].invoke(placement), level.getMaxBuildHeight() - 1,
                    (int) bounds[3].invoke(placement));
                var decision = CityStructureProtection.inspectStructureBox(provider, level.dimension(), box,
                    org.admany.lc2h.config.ConfigManager.CITY_STRUCTURE_REJECTION_BUFFER_CHUNKS);
                if (decision.reject()) { REJECTED.increment(); return true; }
                return false;
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("SeedGen structure bounds unavailable", failure); }
        });
    }
    public static long rejected() { return REJECTED.sum(); }
}
