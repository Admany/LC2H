package org.admany.lc2h.worldgen.async.warmup;

import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.server.MinecraftServer;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.concurrency.async.AsyncManager;
import org.admany.lc2h.concurrency.async.Priority;
import org.admany.lc2h.client.frustum.ChunkPriorityManager;
import org.admany.lc2h.util.server.ServerRescheduler;
import org.admany.lc2h.util.log.RateLimitedLogger;
import org.admany.lc2h.worldgen.async.planner.AsyncMultiChunkPlanner;
import org.admany.lc2h.worldgen.coord.RegionCoord;
import org.admany.lc2h.dev.diagnostics.ViewCullingStats;
import org.admany.lc2h.dev.diagnostics.Lc2hTimingRegistry;
import org.admany.lc2h.util.runtime.Lc2hRuntimeModes;
import org.admany.lc2h.util.chunk.ChunkPostProcessor;
import org.admany.lc2h.util.server.ServerTickLoad;
import org.admany.lc2h.worldgen.lostcities.DeferredTreeQueue;
import org.admany.quantified.core.common.util.TaskScheduler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.util.function.Supplier;

record RegionProviderPair(IDimensionInfo provider, RegionCoord region) {}

public final class AsyncChunkWarmup {
    private static final int REGION_SIZE = 5;
    private static final int CHUNKS_PER_REGION = REGION_SIZE * REGION_SIZE;

    private static final int BOOTSTRAP_MULTICHUNK_WINDOW_SIDE = Math.max(1, Math.min(6,
            Integer.getInteger("lc2h.warmup.bootstrapMultiWindowSide", 3)));

    private static final long STARTUP_DELAY_MS = 0;
    private static long firstCallTime = -1;

    private static final boolean VERBOSE_LOGGING = Boolean.parseBoolean(System.getProperty("lc2h.warmupDebug", "false"));
    private static final int REGION_BATCH_SIZE = Math.max(1, Math.min(4,
        Integer.getInteger("lc2h.warmup.regionBatchSize", Math.max(1, org.admany.lc2h.concurrency.CpuBudget.WORKERS / 4))));
    private static final int MAX_REGION_QUEUE = Math.max(REGION_BATCH_SIZE, Integer.getInteger("lc2h.warmup.maxRegionQueue", 512));
    private static final long PREFETCH_COOLDOWN_MS = Math.max(250L, Long.getLong("lc2h.warmup.prefetchCooldownMs", 2000L));
    private static final int PREFETCH_RADIUS = Math.max(1, Integer.getInteger("lc2h.warmup.prefetchRadius", 2));
    private static final int MAX_CONCURRENT_BATCHES = Math.max(1, Math.min(4,
        Integer.getInteger("lc2h.warmup.maxConcurrentBatches", Math.max(1, org.admany.lc2h.concurrency.CpuBudget.WORKERS / 4))));
    private static final long PLAYER_GRACE_MS = Math.max(0L, Long.getLong("lc2h.warmup.playerGraceMs", 60_000L));
    private static final double MAX_TICK_MS = Math.max(5.0D, Double.parseDouble(System.getProperty("lc2h.warmup.maxTickMs", "35")));
    private static final boolean ENABLE_HEADLESS_WARMUP = Boolean.parseBoolean(System.getProperty("lc2h.warmup.enableHeadless", "false"));

    private static final ConcurrentHashMap<RegionCoord, Long> PRE_SCHEDULE_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<RegionProviderPair> REGION_BUFFER = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger REGION_BUFFER_SIZE = new AtomicInteger(0);
    private static final AtomicBoolean flushScheduled = new AtomicBoolean(false);

    private static volatile long lastPrefetchTime = 0;
    private static RegionCoord lastPrefetchRegion = null;

    private static final java.util.concurrent.atomic.AtomicLong cacheHits = new java.util.concurrent.atomic.AtomicLong(0);
    private static final java.util.concurrent.atomic.AtomicLong cacheMisses = new java.util.concurrent.atomic.AtomicLong(0);
    private static final java.util.concurrent.atomic.AtomicLong regionsProcessed = new java.util.concurrent.atomic.AtomicLong(0);
    private static final java.util.concurrent.atomic.AtomicInteger activeBatches = new java.util.concurrent.atomic.AtomicInteger(0);
    private static final long PRE_SCHEDULE_TTL_MS = Math.max(0L, Long.getLong("lc2h.warmup.preScheduleTtlMs", TimeUnit.MINUTES.toMillis(10)));
    private static final int PRE_SCHEDULE_PRUNE_SCAN = Math.max(10, Integer.getInteger("lc2h.warmup.preSchedulePruneScan", 512));
    private static final int PRE_SCHEDULE_PRUNE_EVERY = Math.max(10, Integer.getInteger("lc2h.warmup.preSchedulePruneEvery", 512));
    private static final AtomicInteger preScheduleOps = new AtomicInteger(0);
    private static final AtomicLong lastFlushKickMs = new AtomicLong(0);
    private static final AtomicLong LAST_PLAYER_JOIN_MS = new AtomicLong(-1L);
    private static final ThreadLocal<Integer> CPU_WARMUP_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final AtomicLong EXTERNAL_WORLDGEN_WARMUP_SKIPS = new AtomicLong(0L);

    private AsyncChunkWarmup() {
    }

    public static boolean isWarmupDebugLoggingEnabled() {
        return VERBOSE_LOGGING;
    }

    public static boolean isPreScheduled(ChunkCoord center) {
        RegionCoord region = RegionCoord.fromChunk(center);
        Long cached = PRE_SCHEDULE_CACHE.get(region);
        if (cached == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (isExpired(cached, now)) {
            PRE_SCHEDULE_CACHE.remove(region, cached);
            return false;
        }
        return true;
    }

    public static void preSchedule(IDimensionInfo provider, ChunkCoord center) {
        if (provider == null || center == null) {
            return;
        }
        if (!prescheduleAllowedForCurrentMode()) {
            return;
        }

        boolean bootstrap = false;
        try {
            MinecraftServer server = org.admany.lc2h.util.server.ServerRescheduler.getServer();

            bootstrap = server == null;
            if (server != null && !canPreschedule(server)) {
                return;
            }
        } catch (Throwable ignored) {
        }

        if (firstCallTime == -1) {
            firstCallTime = System.currentTimeMillis();
        }

        if (System.currentTimeMillis() - firstCallTime < STARTUP_DELAY_MS) {
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Skipping preSchedule due to startup delay ({} ms remaining)",
                    STARTUP_DELAY_MS - (System.currentTimeMillis() - firstCallTime));
            }
            return;
        }

        RegionCoord region = RegionCoord.fromChunk(center);

        long now = System.currentTimeMillis();
        maybePrunePreScheduleCache(now);
        java.util.concurrent.atomic.AtomicBoolean shouldSchedule = new java.util.concurrent.atomic.AtomicBoolean(false);
        PRE_SCHEDULE_CACHE.compute(region, (key, existing) -> {
            if (existing == null || isExpired(existing, now)) {
                shouldSchedule.set(true);
                return now & Long.MAX_VALUE;
            }
            return existing;
        });

        if (!shouldSchedule.get()) {
            cacheHits.incrementAndGet();
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Skipping preSchedule for region {} (cached)", region);
            }
            return;
        }

        cacheMisses.incrementAndGet();
        if (bootstrap) {
            AsyncMultiChunkPlanner.preScheduleWindow(provider, center, BOOTSTRAP_MULTICHUNK_WINDOW_SIDE);
            return;
        }

        if (!enqueueRegion(provider, region)) {
            return;
        }

        int buffered = REGION_BUFFER_SIZE.get();
        if (VERBOSE_LOGGING) {
            LC2H.LOGGER.debug("Queued region {} for warmup (buffer size {})", region, buffered);
        }

        if (buffered >= REGION_BATCH_SIZE) {
            requestFlush(true);
        } else {
            requestFlush(false);
        }
    }

    public static void notifyPlayerJoin() {
        LAST_PLAYER_JOIN_MS.set(System.currentTimeMillis());
    }

    public static void notifyPlayerLeave(MinecraftServer server) {
        if (server == null) {
            return;
        }
        try {
            if (server.getPlayerList() == null || server.getPlayerList().getPlayerCount() == 0) {
                LAST_PLAYER_JOIN_MS.set(-1L);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean canWarmup(MinecraftServer server) {
        if (server == null) {
            return false;
        }
        try {
            if (ServerTickLoad.shouldPauseNonCritical(server)) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        int playerCount = 0;
        try {
            if (server.getPlayerList() != null) {
                playerCount = server.getPlayerList().getPlayerCount();
            }
        } catch (Throwable ignored) {
        }
        if (playerCount <= 0) {
            return ENABLE_HEADLESS_WARMUP;
        }
        long lastJoin = LAST_PLAYER_JOIN_MS.get();
        long now = System.currentTimeMillis();
        if (lastJoin > 0 && (now - lastJoin) < PLAYER_GRACE_MS) {
            return false;
        }
        try {
            if (server.getAverageTickTime() > MAX_TICK_MS) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static boolean canPreschedule(MinecraftServer server) {
        return canWarmup(server);
    }

    public static boolean shouldAcceptPreschedule() {
        if (!prescheduleAllowedForCurrentMode()) {
            return false;
        }
        MinecraftServer server = ServerRescheduler.getServer();

        return server == null || canPreschedule(server);
    }

    public static boolean shouldWarmupFromCurrentThread(Object region) {
        if (org.admany.lc2h.compat.DHCompat.isDistantWorldgen(region)) {
            EXTERNAL_WORLDGEN_WARMUP_SKIPS.incrementAndGet();
            return false;
        }
        return true;
    }

    public static long getExternalWorldgenWarmupSkips() {
        return EXTERNAL_WORLDGEN_WARMUP_SKIPS.get();
    }

    private static boolean prescheduleAllowedForCurrentMode() {
        return !Lc2hRuntimeModes.anyParityAutorun();
    }

    public static boolean isCpuWarmupExecution() {
        return CPU_WARMUP_DEPTH.get() > 0;
    }

    public static <T> T runWithinCpuWarmup(Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        CPU_WARMUP_DEPTH.set(CPU_WARMUP_DEPTH.get() + 1);
        try {
            return action.get();
        } finally {
            CPU_WARMUP_DEPTH.set(Math.max(0, CPU_WARMUP_DEPTH.get() - 1));
        }
    }

    private static void flushRegionBatch() {
        long flushStartNs = System.nanoTime();
        if (REGION_BUFFER_SIZE.get() == 0) {
            return;
        }

        int pendingBeforeFlush = REGION_BUFFER_SIZE.get();
        if (VERBOSE_LOGGING) {
            LC2H.LOGGER.debug("Flushing region warmup queue (pending={})", pendingBeforeFlush);
        } else if (pendingBeforeFlush > 0) {
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("LC2H warmup: submitting {} regions for background processing", pendingBeforeFlush);
            } else if (org.admany.lc2h.config.ConfigManager.ENABLE_DEBUG_LOGGING) {
                LC2H.LOGGER.debug("LC2H warmup: submitting {} regions for background processing", pendingBeforeFlush);
            } else {
                LC2H.LOGGER.debug("LC2H warmup: submitting {} regions for background processing", pendingBeforeFlush);
            }
        }
        long startTime = System.nanoTime();

        try {
            int maxRegions = effectiveRegionBatchSize();
            List<RegionProviderPair> regionsToProcess;
            regionsToProcess = new ArrayList<>(Math.min(maxRegions, pendingBeforeFlush));
            RegionProviderPair next;
            while (regionsToProcess.size() < maxRegions && (next = REGION_BUFFER.poll()) != null) {
                regionsToProcess.add(next);
            }
            int drained = regionsToProcess.size();
            if (drained > 0) {
                int remaining = REGION_BUFFER_SIZE.addAndGet(-drained);
                if (remaining < 0) {
                    REGION_BUFFER_SIZE.set(0);
                }
            }
            if (regionsToProcess.isEmpty()) {
                return;
            }

            List<RegionProviderPair> filteredRegions = new ArrayList<>(regionsToProcess.size());
            for (RegionProviderPair pair : regionsToProcess) {
                RegionCoord region = pair.region();
                if (shouldCullWarmup() && !isRegionInView(region)) {
                    ViewCullingStats.recordWarmupBatch(1);
                    continue;
                }
                if (VERBOSE_LOGGING) {
                    LC2H.LOGGER.debug("Scheduling region warmup task for {}", region);
                }
                filteredRegions.add(pair);
            }
            if (!filteredRegions.isEmpty()) {
                activeBatches.incrementAndGet();
                CompletableFuture<?> regionBatchFuture = submitCpuRegionBatch(filteredRegions);

                regionBatchFuture.whenComplete((results, throwable) -> {
                    activeBatches.decrementAndGet();
                    if (throwable != null) {
                        LC2H.LOGGER.error("Region batch warmup failed: {}", throwable.getMessage());
                    } else {
                        long endTime = System.nanoTime();
                        long processedSoFar = regionsProcessed.addAndGet(filteredRegions.size());
                        if (VERBOSE_LOGGING) {
                            LC2H.LOGGER.debug("Completed region batch warmup for {} regions in {} ms",
                                filteredRegions.size(), (endTime - startTime) / 1_000_000);
                        } else {
                            LC2H.LOGGER.debug("LC2H warmup: processed {} regions in {} ms",
                                filteredRegions.size(), (endTime - startTime) / 1_000_000);
                        }

                        if (processedSoFar % 10 == 0) {
                            long total = cacheHits.get() + cacheMisses.get();
                            double hitRate = total > 0 ? (cacheHits.get() * 100.0) / total : 0.0;
                            LC2H.LOGGER.debug("Region Warmup Stats - Cache hit rate: {}%, Regions: {}, Active: {}",
                                String.format(java.util.Locale.ROOT, "%.1f", hitRate), processedSoFar, activeBatches.get());
                        }
                    }
                });
            }
        } catch (Throwable t) {
            LC2H.LOGGER.error("Region flush batch failed: {}", t.getMessage());
        } finally {
            Lc2hTimingRegistry.record("warmup.flush_region_batch", System.nanoTime() - flushStartNs);
        }
    }

    private static CompletableFuture<List<Boolean>> submitCpuRegionBatch(List<RegionProviderPair> regionsToProcess) {
        List<CompletableFuture<Boolean>> futures = new ArrayList<>(regionsToProcess.size());
        for (RegionProviderPair pair : regionsToProcess) {
            IDimensionInfo provider = pair.provider();
            RegionCoord region = pair.region();
            String taskName = "region-warmup-" + region;
            futures.add(TaskScheduler.<Boolean>submitCpuTask(
                "lc2h",
                taskName,
                taskName.hashCode(),
                () -> {
                    long taskStartNs = System.nanoTime();
                    try {
                        processEntireRegion(provider, region);
                        return true;
                    } finally {
                        Lc2hTimingRegistry.record("warmup.region_task", System.nanoTime() - taskStartNs);
                    }
                },
                null
            ));
        }
        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).thenApply(ignored -> {
            List<Boolean> results = new ArrayList<>(futures.size());
            for (CompletableFuture<Boolean> future : futures) {
                results.add(future.join());
            }
            return results;
        });
    }
    private static void requestFlush(boolean immediate) {
        if (!flushScheduled.compareAndSet(false, true)) {
            return;
        }

        Runnable dispatcher = () -> {
            if (activeBatches.get() >= effectiveMaxConcurrentBatches()) {
                if (VERBOSE_LOGGING) {
                    LC2H.LOGGER.debug("Deferring region warmup flush; active batches={}", activeBatches.get());
                }
                flushScheduled.set(false);
                AsyncManager.runLater("region-warmup-flush-retry", () -> requestFlush(false), 50L, Priority.LOW);
                return;
            }

            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Dispatching region warmup flush (inflight batches={})", activeBatches.get());
            }
            AsyncManager.submitTask("region-warmup-flush", () -> {
                flushRegionBatch();
            }, null, Priority.LOW).whenComplete((ignored, throwable) -> {
                flushScheduled.set(false);
                if (VERBOSE_LOGGING) {
                    LC2H.LOGGER.debug("Region warmup flush complete (inflight batches={})", activeBatches.get());
                }
            });
        };

        if (immediate) {
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Immediate flush requested (buffer size={})", REGION_BUFFER_SIZE.get());
            }
            dispatcher.run();
        } else {
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Scheduled delayed flush (buffer size={})", REGION_BUFFER_SIZE.get());
            }
            AsyncManager.runLater("region-warmup-flush", dispatcher, 50L, Priority.LOW);
        }
    }

    private static int effectiveRegionBatchSize() {
        int base = REGION_BATCH_SIZE;
        double tickMs = ServerTickLoad.getSmoothedTickMs();
        if (tickMs >= 48.0D) {
            base = Math.max(1, base / 2);
        } else if (tickMs >= 40.0D) {
            base = Math.max(1, (int) Math.round(base * 0.75));
        }
        int pendingScans = ChunkPostProcessor.getPendingScanCount();
        int deferredTrees = DeferredTreeQueue.pendingCountAll() + DeferredTreeQueue.readyCountAll();
        if (pendingScans >= 32 || deferredTrees >= 80 || tickMs >= 32.0D) {
            base = Math.max(1, base / 2);
        } else if (pendingScans >= 20 || deferredTrees >= 48 || tickMs >= 28.0D) {
            base = Math.max(1, (int) Math.round(base * 0.75D));
        }
        return Math.max(1, base);
    }

    private static int effectiveMaxConcurrentBatches() {
        int base = MAX_CONCURRENT_BATCHES;
        double tickMs = ServerTickLoad.getSmoothedTickMs();
        if (tickMs >= 48.0D) {
            base = Math.max(1, base / 2);
        } else if (tickMs >= 40.0D) {
            base = Math.max(1, (int) Math.round(base * 0.75));
        }
        int pendingScans = ChunkPostProcessor.getPendingScanCount();
        int deferredTrees = DeferredTreeQueue.pendingCountAll() + DeferredTreeQueue.readyCountAll();
        if (pendingScans >= 24 || deferredTrees >= 64 || tickMs >= 28.0D) {
            base = 1;
        }
        return Math.max(1, base);
    }

    public static void kickFlushMaybe() {
        if (REGION_BUFFER_SIZE.get() == 0) {
            return;
        }
        if (activeBatches.get() >= effectiveMaxConcurrentBatches()) {
            return;
        }
        long now = System.currentTimeMillis();
        long last = lastFlushKickMs.get();
        if (now - last < 50L) {
            return;
        }
        if (!lastFlushKickMs.compareAndSet(last, now)) {
            return;
        }
        requestFlush(true);
    }

    private static void processEntireRegion(IDimensionInfo provider, RegionCoord region) {
        runWithinCpuWarmup(() -> {
            if (VERBOSE_LOGGING) {
                LC2H.LOGGER.debug("Processing entire region {}", region);
            }

            long startTime = System.nanoTime();

            try {
                for (int localX = 0; localX < REGION_SIZE; localX++) {
                    for (int localZ = 0; localZ < REGION_SIZE; localZ++) {
                        ChunkCoord chunk = region.getChunk(localX, localZ);

                        AsyncMultiChunkPlanner.preSchedule(provider, chunk);
                    }
                }

                long endTime = System.nanoTime();
                if (VERBOSE_LOGGING) {
                    LC2H.LOGGER.debug("Completed region {} in {} ms", region, (endTime - startTime) / 1_000_000);
                }
            } catch (Throwable t) {
                LC2H.LOGGER.error("Failed to process region {}: {}", region, t.getMessage());
                throw t;
            }
            return Boolean.TRUE;
        });
    }

    public static void startBackgroundPrefetch(IDimensionInfo provider, ChunkCoord playerChunk) {
        long now = System.currentTimeMillis();

        if (now - lastPrefetchTime < PREFETCH_COOLDOWN_MS) {
            return;
        }

        RegionCoord playerRegion = RegionCoord.fromChunk(playerChunk);

        if (lastPrefetchRegion != null) {
            int distance = Math.abs(playerRegion.regionX() - lastPrefetchRegion.regionX()) +
                           Math.abs(playerRegion.regionZ() - lastPrefetchRegion.regionZ());
            if (distance < 1) {
                return;
            }
        }

        lastPrefetchTime = now;
        lastPrefetchRegion = playerRegion;

        if (VERBOSE_LOGGING) {
            LC2H.LOGGER.debug("Starting background prefetch for region {}", playerRegion);
        }

        try {
            for (int dx = -PREFETCH_RADIUS; dx <= PREFETCH_RADIUS; dx++) {
                for (int dz = -PREFETCH_RADIUS; dz <= PREFETCH_RADIUS; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    RegionCoord targetRegion = new RegionCoord(
                        playerRegion.regionX() + dx,
                        playerRegion.regionZ() + dz,
                        playerRegion.dimension()
                    );
                    ChunkCoord prefetchChunk = targetRegion.getChunk(0, 0);
                    preSchedule(provider, prefetchChunk);
                }
            }
        } catch (Throwable t) {
            LC2H.LOGGER.error("Background region prefetch setup failed for {}: {}", playerRegion, t.getMessage());
        }
    }

    public static int getRegionBufferSize() {
        return REGION_BUFFER_SIZE.get();
    }

    public static int getActiveBatchCount() {
        return activeBatches.get();
    }

    public static long getCacheHits() {
        return cacheHits.get();
    }

    public static long getCacheMisses() {
        return cacheMisses.get();
    }

    public static int pruneExpiredEntries() {
        return pruneExpiredEntries(System.currentTimeMillis());
    }

    private static int pruneExpiredEntries(long now) {
        if (PRE_SCHEDULE_TTL_MS <= 0 || PRE_SCHEDULE_CACHE.isEmpty()) {
            return 0;
        }
        int removed = 0;
        int scanned = 0;
        for (Map.Entry<RegionCoord, Long> entry : PRE_SCHEDULE_CACHE.entrySet()) {
            if (PRE_SCHEDULE_PRUNE_SCAN > 0 && scanned >= PRE_SCHEDULE_PRUNE_SCAN) {
                break;
            }
            scanned++;
            Long value = entry.getValue();
            if (value != null && isExpired(value, now)) {
                if (PRE_SCHEDULE_CACHE.remove(entry.getKey(), value)) {
                    removed++;
                }
            }
        }
        return removed;
    }

    public static void shutdown() {
        REGION_BUFFER.clear();
        REGION_BUFFER_SIZE.set(0);
        PRE_SCHEDULE_CACHE.clear();
        flushScheduled.set(false);
        activeBatches.set(0);
    }

    private static boolean enqueueRegion(IDimensionInfo provider, RegionCoord region) {
        if (shouldCullWarmup() && !isRegionInView(region)) {
            ViewCullingStats.recordWarmupQueue(1);
            return false;
        }
        int current;
        while (true) {
            current = REGION_BUFFER_SIZE.get();
            if (current >= MAX_REGION_QUEUE) {
                RateLimitedLogger.warn(
                    "lc2h-warmup-queue-full",
                    "LC2H warmup: region queue full ({} >= {}). Dropping {}",
                    current,
                    MAX_REGION_QUEUE,
                    region
                );
                return false;
            }
            if (REGION_BUFFER_SIZE.compareAndSet(current, current + 1)) {
                break;
            }
        }
        REGION_BUFFER.add(new RegionProviderPair(provider, region));
        return true;
    }

    private static boolean shouldCullWarmup() {
        MinecraftServer server = ServerRescheduler.getServer();
        if (server == null) {
            return false;
        }
        try {
            if (server.getPlayerList() == null || server.getPlayerList().getPlayerCount() == 0) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
        return true;
    }

    private static boolean isRegionInView(RegionCoord region) {
        if (region == null || region.dimension() == null) {
            return true;
        }
        return ChunkPriorityManager.isRegionWithinViewDistance(
            region.dimension().location(),
            region.getMinChunkX(),
            region.getMaxChunkX(),
            region.getMinChunkZ(),
            region.getMaxChunkZ()
        );
    }

    private static boolean isExpired(long encoded, long nowMs) {
        if (PRE_SCHEDULE_TTL_MS <= 0) {
            return false;
        }
        long ts = encoded & Long.MAX_VALUE;
        return (nowMs - ts) > PRE_SCHEDULE_TTL_MS;
    }

    private static void maybePrunePreScheduleCache(long nowMs) {
        if (PRE_SCHEDULE_TTL_MS <= 0) {
            return;
        }
        int ops = preScheduleOps.incrementAndGet();
        if (ops < PRE_SCHEDULE_PRUNE_EVERY) {
            return;
        }
        if (!preScheduleOps.compareAndSet(ops, 0)) {
            return;
        }
        pruneExpiredEntries(nowMs);
    }
}
