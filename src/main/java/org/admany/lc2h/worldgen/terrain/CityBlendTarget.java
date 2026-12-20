package org.admany.lc2h.worldgen.terrain;

import java.util.function.Supplier;

public final class CityBlendTarget {
    private static final ThreadLocal<Target> CURRENT = new ThreadLocal<>();

    private CityBlendTarget() {
    }

    public record Target(int chunkX, int chunkZ) {
    }

    public static Target current() {
        return CURRENT.get();
    }

    public static <T> T with(int chunkX, int chunkZ, Supplier<T> action) {
        Target previous = CURRENT.get();
        CURRENT.set(new Target(chunkX, chunkZ));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
