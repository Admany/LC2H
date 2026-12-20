package org.admany.lc2h.worldgen.terrain;

import java.lang.reflect.Method;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;

public final class ZerixDensityLink {
    private static final String REGISTRY = "org.admany.zerix.core.gen.chunk.ZerixHookActivity";
    private static final String MIXIN = "org.admany.lc2h.mixin.minecraft.worldgen.MixinNoiseChunkCityDensityTransform";

    private ZerixDensityLink() {
    }

    public static void register() {
        try {
            Class<?> registry = Class.forName(REGISTRY, false, ZerixDensityLink.class.getClassLoader());
            Method method = registry.getMethod("register", String.class, BiPredicate.class);
            BiPredicate<Object, long[]> probe = ZerixDensityLink::active;
            method.invoke(null, MIXIN, probe);
            Method shiftMethod = registry.getMethod("registerYShift", String.class, Predicate.class, ToIntBiFunction.class);
            Predicate<Object> modelable = ZerixDensityLink::modelable;
            ToIntBiFunction<Object, long[]> offset = ZerixDensityLink::offset;
            shiftMethod.invoke(null, MIXIN, modelable, offset);
        } catch (ReflectiveOperationException | LinkageError absent) {
        }
    }

    private static boolean modelable(Object blender) {
        return blender instanceof CityDensityTransform transform && transform.lc2h$isNativeShiftModelable();
    }

    private static int offset(Object blender, long[] column) {
        double shift = ((CityDensityTransform) blender).lc2h$verticalDensityShift((int) column[0], (int) column[1]);
        return shift > 0.0D ? (int) Math.round(shift) : 0;
    }

    private static boolean active(Object blender, long[] box) {
        if (!(blender instanceof CityDensityTransform transform)) {
            return false;
        }
        if (!transform.lc2h$isDensityTransformActive()) {
            return false;
        }
        for (int z = (int) box[1]; z <= (int) box[3]; z++) {
            for (int x = (int) box[0]; x <= (int) box[2]; x++) {
                if (transform.lc2h$verticalDensityShift(x, z) > 0.0D) {
                    return true;
                }
            }
        }
        return false;
    }
}
