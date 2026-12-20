package org.admany.lc2h.worldgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

public final class PaletteDrawProbe {
    public static final boolean ON = Boolean.getBoolean("lc2h.debug.paletteDraws");
    private static final Map<Object, Data> BY_CONTEXT = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<Long, Data> BY_CHUNK = new ConcurrentHashMap<>();
    private static final StackWalker WALKER = StackWalker.getInstance();

    private PaletteDrawProbe() {
    }

    public static final class Data {
        final int chunkX;
        final int chunkZ;
        final AtomicLong draws = new AtomicLong();
        final Map<String, AtomicLong> callers = new ConcurrentHashMap<>();
        final List<String> lookups = java.util.Collections.synchronizedList(new ArrayList<>());

        Data(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }
    }

    public static void opened(Object context, int chunkX, int chunkZ) {
        if (context == null) return;
        Data data = new Data(chunkX, chunkZ);
        BY_CONTEXT.put(context, data);
        Data prior = BY_CHUNK.putIfAbsent(((long) chunkX << 32) ^ (chunkZ & 0xffffffffL), data);
        if (prior != null) {
            BY_CONTEXT.put(context, prior);
            data = prior;
        }
        CURRENT_DATA.set(data);
    }

    public static void draw(Object context) {
        if (context == null) return;
        Data data = BY_CONTEXT.get(context);
        if (data == null) return;
        data.draws.incrementAndGet();
        String key = WALKER.walk(frames -> frames.skip(3).limit(4)
            .map(f -> simple(f.getClassName()) + "." + f.getMethodName())
            .collect(Collectors.joining("<")));
        data.callers.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
    }

    private static final Map<Long, String> HEIGHTS = new ConcurrentHashMap<>();

    private static final ThreadLocal<Data> CURRENT_DATA = new ThreadLocal<>();
    private static final AtomicLong CHECKS = new AtomicLong();
    private static final AtomicLong CHECK_MISMATCHES = new AtomicLong();
    private static final List<String> CHECK_SAMPLES = java.util.Collections.synchronizedList(new ArrayList<>());

    public static void heightCheck(int chunkX, int chunkZ, int first, int second, String worldType) {
        CHECKS.incrementAndGet();
        if (first != second) {
            CHECK_MISMATCHES.incrementAndGet();
            if (CHECK_SAMPLES.size() < 40) {
                CHECK_SAMPLES.add(chunkX + "," + chunkZ + " " + worldType + "=" + first + " level=" + second);
            }
        }
    }

    public static void height(int chunkX, int chunkZ, int height, String source) {
        if (!ON) return;
        Data current = CURRENT_DATA.get();
        if (current != null && current.lookups.size() < 400) {
            current.lookups.add(chunkX + "," + chunkZ + "=" + height);
        }
        long k = ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
        String v = height + ":" + source;
        HEIGHTS.merge(k, v, (a, b) -> a.contains(b) || a.length() > 2000 ? a : a + "|" + b);
    }

    private static String simple(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(dot + 1);
    }

    public static String diagnostics() {
        if (!ON) return "off";
        List<String> lines = new ArrayList<>();
        BY_CHUNK.values().stream()
            .sorted((a, b) -> a.chunkX != b.chunkX ? Integer.compare(a.chunkX, b.chunkX) : Integer.compare(a.chunkZ, b.chunkZ))
            .forEach(d -> {
                lines.add("C " + d.chunkX + " " + d.chunkZ + " " + d.draws.get());
                d.callers.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(e -> lines.add("  " + e.getValue().get() + " " + e.getKey()));
                synchronized (d.lookups) {
                    lines.add("L " + d.chunkX + " " + d.chunkZ + " " + String.join(" ", d.lookups));
                }
            });
        HEIGHTS.forEach((k, v) -> lines.add("H " + (int) (k >> 32) + " " + (int) (long) k + " " + v));
        try {
            Files.write(Path.of("lc2h-palette-draws.txt"), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
        return "chunks=" + BY_CHUNK.size() + " heightChecks=" + CHECKS.get() + " heightMismatches=" + CHECK_MISMATCHES.get()
            + " samples=" + CHECK_SAMPLES;
    }
}
