package org.admany.lc2h.worldgen.sched;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongPredicate;

public final class FeatureOrder {
    public static final boolean ON = !"false".equalsIgnoreCase(System.getProperty("lc2h.deterministic", "true"))
        && !"false".equalsIgnoreCase(System.getProperty("lc2h.featureOrder", "true"));

    private static final TicketType<ChunkPos> TICKET =
        TicketType.create("lc2h_feature_order", Comparator.comparingLong(ChunkPos::toLong), 1200);
    private static final int TRIM_AT = 262_144;

    private static final ConcurrentHashMap<Long, CompletableFuture<Void>> STATE = new ConcurrentHashMap<>();
    private static final Set<Long> TICKET_REQUESTS = ConcurrentHashMap.newKeySet();

    private static final LongAdder IMMEDIATE = new LongAdder();
    private static final LongAdder DEFERRED = new LongAdder();
    private static final LongAdder REQUESTS = new LongAdder();
    private static final LongAdder TICKETS = new LongAdder();
    private static final LongAdder FAILURES = new LongAdder();
    private static final LongAdder SKIPPED = new LongAdder();

    private FeatureOrder() {
    }

    static int color(int x, int z) {
        return Math.floorMod(x, 3) + 3 * Math.floorMod(z, 3);
    }

    private static long key(int x, int z) {
        return ChunkPos.asLong(x, z);
    }

    static void submit(ServerLevel level, LongPredicate eligible, int x, int z, Runnable features, Executor target, boolean inline) {
        CompletableFuture<Void> mine = STATE.computeIfAbsent(key(x, z), k -> new CompletableFuture<>());
        Runnable run = () -> {
            try {
                features.run();
            } finally {
                mine.complete(null);
            }
        };
        int c = color(x, z);
        List<CompletableFuture<Void>> waits = null;
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                int nx = x + dx;
                int nz = z + dz;
                if (color(nx, nz) >= c) {
                    continue;
                }
                CompletableFuture<Void> done = predecessor(level, eligible, nx, nz);
                if (done != null && !done.isDone()) {
                    if (waits == null) {
                        waits = new ArrayList<>();
                    }
                    waits.add(done);
                }
            }
        }
        if (waits == null) {
            IMMEDIATE.increment();
            if (inline) {
                run.run();
            } else {
                target.execute(run);
            }
            return;
        }
        DEFERRED.increment();
        CompletableFuture.allOf(waits.toArray(new CompletableFuture[0]))
            .whenComplete((ignored, failure) -> target.execute(run));
        trim();
    }

    private static CompletableFuture<Void> predecessor(ServerLevel level, LongPredicate eligible, int x, int z) {
        long k = key(x, z);
        CompletableFuture<Void> existing = STATE.get(k);
        if (existing != null) {
            return existing;
        }
        if (!eligible.test(k)) {
            SKIPPED.increment();
            return null;
        }
        CompletableFuture<Void> created = new CompletableFuture<>();
        existing = STATE.putIfAbsent(k, created);
        if (existing != null) {
            return existing;
        }
        REQUESTS.increment();
        TICKET_REQUESTS.add(k);
        try {
            level.getChunkSource().getChunkFuture(x, z, ChunkStatus.FEATURES, true).whenComplete((result, failure) -> {
                if (failure != null || result == null || result.left().isEmpty()) {
                    FAILURES.increment();
                }
                created.complete(null);
            });
        } catch (Throwable t) {
            FAILURES.increment();
            created.complete(null);
        }
        return created;
    }

    public static void onMainThreadRequest(ServerChunkCache cache, int x, int z, ChunkStatus status) {
        if (status != ChunkStatus.FEATURES || TICKET_REQUESTS.isEmpty()) {
            return;
        }
        long k = key(x, z);
        if (!TICKET_REQUESTS.remove(k)) {
            return;
        }
        ChunkPos pos = new ChunkPos(x, z);
        cache.addRegionTicket(TICKET, pos, -ChunkStatus.getDistance(ChunkStatus.FEATURES), pos);
        TICKETS.increment();
    }

    private static void trim() {
        if (STATE.size() < TRIM_AT) {
            return;
        }
        STATE.entrySet().removeIf(e -> e.getValue().isDone());
    }

    public static String diagnostics() {
        return "on=" + ON + " immediate=" + IMMEDIATE.sum() + " deferred=" + DEFERRED.sum()
            + " requests=" + REQUESTS.sum() + " skipped=" + SKIPPED.sum() + " tickets=" + TICKETS.sum() + " failures=" + FAILURES.sum()
            + " tracked=" + STATE.size();
    }
}
