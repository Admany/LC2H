package org.admany.lc2h.worldgen.lostcities;

import java.util.function.Supplier;

public final class PlannerHotPath {
    private static final ThreadLocal<Integer> DEPTH = org.admany.lc2h.util.FastThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Boolean> EXTERNAL_WORLDGEN = new org.admany.lc2h.util.FastThreadLocal<>();
    private static final ThreadLocal<NameVerdict> NAME_VERDICT = new org.admany.lc2h.util.FastThreadLocal<>();
    private static final StackWalker WALKER = StackWalker.getInstance();

    private PlannerHotPath() {
    }

    private static final class NameVerdict {
        private String name;
        private boolean external;
    }

    public static boolean isActive() {
        return DEPTH.get() > 0;
    }

    public static boolean shouldAvoidBlocking() {
        if (org.admany.lc2h.worldgen.Determinism.ON) {
            return false;
        }
        if (isActive() || LostCityGenerationHotPath.isActive()) {
            return true;
        }
        Boolean cached = EXTERNAL_WORLDGEN.get();
        if (Boolean.TRUE.equals(cached)) {
            return true;
        }
        Thread thread = Thread.currentThread();
        boolean external = nameIsExternal(thread);
        if (!external) {
            external = WALKER.walk(frames -> frames.anyMatch(
                frame -> isExternalOwner(frame.getClassName())));
        }
        if (external) {
            EXTERNAL_WORLDGEN.set(Boolean.TRUE);
        } else if (cached != null) {
            EXTERNAL_WORLDGEN.remove();
        }
        return external;
    }

    private static boolean nameIsExternal(Thread thread) {
        String name = thread.getName();
        NameVerdict verdict = NAME_VERDICT.get();
        if (verdict == null) {
            verdict = new NameVerdict();
            NAME_VERDICT.set(verdict);
        }
        if (verdict.name == name) {
            return verdict.external;
        }
        boolean external = containsIgnoreCase(name, "c2me")
            || containsIgnoreCase(name, "fastchunkgen")
            || containsIgnoreCase(name, "chunk gen")
            || containsIgnoreCase(name, "chunk-generation")
            || containsIgnoreCase(name, "generation worker");
        verdict.name = name;
        verdict.external = external;
        return external;
    }

    private static boolean isExternalOwner(String owner) {
        return containsIgnoreCase(owner, "c2me") || containsIgnoreCase(owner, "fastchunkgen");
    }

    private static boolean containsIgnoreCase(String haystack, String lowerNeedle) {
        int needleLength = lowerNeedle.length();
        int limit = haystack.length() - needleLength;
        for (int start = 0; start <= limit; start++) {
            if (haystack.regionMatches(true, start, lowerNeedle, 0, needleLength)) {
                return true;
            }
        }
        return false;
    }

    public static <T> T run(Supplier<T> supplier) {
        DEPTH.set(DEPTH.get() + 1);
        try {
            return supplier.get();
        } finally {
            int next = DEPTH.get() - 1;
            if (next <= 0) {
                DEPTH.remove();
            } else {
                DEPTH.set(next);
            }
        }
    }
}
