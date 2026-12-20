package org.admany.lc2h.worldgen.lostcities;

import java.util.concurrent.atomic.LongAdder;

public final class CityFeatureGuard {
    public static final boolean DUNGEONS =
        !"false".equalsIgnoreCase(System.getProperty("lc2h.cityDungeonGuard", "true"));
    public static final int DUNGEON_REACH = 5;

    private static final LongAdder BLOCKED = new LongAdder();
    private static final LongAdder ALLOWED = new LongAdder();

    private CityFeatureGuard() {
    }

    public static void dungeonBlocked() {
        BLOCKED.increment();
    }

    public static void dungeonAllowed() {
        ALLOWED.increment();
    }

    public static String diagnostics() {
        return "dungeons=" + DUNGEONS + " blocked=" + BLOCKED.sum() + " allowed=" + ALLOWED.sum();
    }
}
