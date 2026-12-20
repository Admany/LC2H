package org.admany.lc2h.worldgen.async;

import java.util.function.BooleanSupplier;

public final class ForceLoadContext {
    private static final ThreadLocal<Request> CURRENT = new ThreadLocal<>();

    private ForceLoadContext() {
    }

    public static boolean run(Object level, int chunkX, int chunkZ, BooleanSupplier action) {
        Request previous = CURRENT.get();
        CURRENT.set(new Request(level, chunkX, chunkZ));
        try {
            return action.getAsBoolean();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public static boolean matches(Object level, int chunkX, int chunkZ) {
        Request request = CURRENT.get();
        return request != null && request.level == level
            && request.chunkX == chunkX && request.chunkZ == chunkZ;
    }

    private record Request(Object level, int chunkX, int chunkZ) {
    }
}
