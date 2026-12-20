package org.admany.lc2h.worldgen.terrain;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import org.admany.lc2h.util.PackedCoordinateKey;
import org.admany.lc2h.worldgen.lostcities.PlannerHotPath;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

public final class NaturalHeightSampler {
    private static final Heightmap.Types TYPE = Heightmap.Types.OCEAN_FLOOR_WG;

    private static final int MAX_CACHED_CHUNKS = Math.max(4096,
        Integer.getInteger("lc2h.terrain.naturalHeight.cacheMax", 1 << 17));

    private static final int SAMPLE_FAILED = Integer.MIN_VALUE;

    private static final Map<ServerLevel, LevelSampler> SAMPLERS = new ConcurrentHashMap<>();
    private static final AtomicLong SAMPLES = new AtomicLong();
    private static final java.util.concurrent.atomic.LongAdder HITS = new java.util.concurrent.atomic.LongAdder();
    private static final AtomicLong FAILURES = new AtomicLong();
    private static final AtomicLong EVICTIONS = new AtomicLong();
    private static final AtomicLong EROSION_FAILURES = new AtomicLong();
    private static final java.util.concurrent.atomic.LongAdder EROSION_HITS = new java.util.concurrent.atomic.LongAdder();
    private static final AtomicLong EROSION_SAMPLES = new AtomicLong();
    private static final AtomicLong HEIGHT_FLIGHT_WAITS = new AtomicLong();
    private static final AtomicLong HEIGHT_NON_BLOCKING_FALLBACKS = new AtomicLong();
    private static final AtomicLong RESIDENT_PUBLISHES = new AtomicLong();
    private static final java.util.concurrent.atomic.LongAdder EXACT_SOURCE_REUSES = new java.util.concurrent.atomic.LongAdder();

    private NaturalHeightSampler() {
    }

    public static LevelSampler forLevel(WorldGenLevel world) {
        if (world == null) {
            return null;
        }
        ServerLevel level;
        try {
            level = world.getLevel();
        } catch (Throwable ignored) {
            return null;
        }
        if (level == null) {
            return null;
        }
        LevelSampler existing = SAMPLERS.get(level);
        if (existing != null) {
            return existing;
        }
        LevelSampler created = create(level);
        if (created == null) {
            return null;
        }
        LevelSampler previous = SAMPLERS.putIfAbsent(level, created);
        return previous == null ? created : previous;
    }

    private static LevelSampler create(ServerLevel level) {
        try {
            ServerChunkCache source = level.getChunkSource();
            ChunkGenerator generator = source.getGenerator();
            RandomState randomState = source.randomState();
            if (generator == null || randomState == null) {
                return null;
            }
            return new LevelSampler(generator, randomState, level);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void clear() {
        SAMPLERS.clear();
    }

    public static String diagnostics() {
        long samples = SAMPLES.get();
        long hits = HITS.sum();
        long total = samples + hits;
        return "levels=" + SAMPLERS.size()
            + ", generatorSamples=" + samples
            + ", cacheHits=" + hits
            + ", hitRate=" + (total == 0 ? "n/a"
                : String.format(java.util.Locale.ROOT, "%.1f%%", 100.0D * hits / total))
            + ", failures=" + FAILURES.get()
            + ", cacheDrops=" + EVICTIONS.get()
            + ", erosionFailures=" + EROSION_FAILURES.get()
            + ", erosionHits=" + EROSION_HITS.sum()
            + ", erosionSamples=" + EROSION_SAMPLES.get()
            + ", heightFlightWaits=" + HEIGHT_FLIGHT_WAITS.get()
            + ", heightNonBlockingFallbacks=" + HEIGHT_NON_BLOCKING_FALLBACKS.get()
            + ", residentPublishes=" + RESIDENT_PUBLISHES.get()
            + ", exactSourceReuses=" + EXACT_SOURCE_REUSES.sum()
            + ", cached=" + SAMPLERS.values().stream().mapToInt(s -> s.heights.size()).sum()
            + ", cachedErosion=" + SAMPLERS.values().stream().mapToInt(s -> s.erosion.size()).sum();
    }

    public static final class LevelSampler {
        public ServerLevel level() {
            return heightAccessor instanceof ServerLevel level ? level : null;
        }

        private final ChunkGenerator generator;
        private final RandomState randomState;
        private final LevelHeightAccessor heightAccessor;
        private final ConcurrentHashMap<Long, Integer> heights = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, Integer> exactHeights = new ConcurrentHashMap<>();
        private final ConcurrentLinkedQueue<Long> heightOrder = new ConcurrentLinkedQueue<>();
        private final ConcurrentHashMap<Long, CompletableFuture<Integer>> heightFlights =
            new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Long, Double> erosion = new ConcurrentHashMap<>();
        private final ConcurrentLinkedQueue<Long> erosionOrder = new ConcurrentLinkedQueue<>();

        private LevelSampler(ChunkGenerator generator,
                             RandomState randomState,
                             LevelHeightAccessor heightAccessor) {
            this.generator = generator;
            this.randomState = randomState;
            this.heightAccessor = heightAccessor;
        }

        public int chunkHeight(int chunkX, int chunkZ) {
            long key = PackedCoordinateKey.of(chunkX, chunkZ);
            Integer cached = this.heights.get(key);
            if (cached != null) {
                HITS.increment();
                return cached;
            }
            CompletableFuture<Integer> created = new CompletableFuture<>();
            CompletableFuture<Integer> existing = this.heightFlights.putIfAbsent(key, created);
            if (existing != null) {
                HEIGHT_FLIGHT_WAITS.incrementAndGet();
                Integer ready = existing.getNow(null);
                if (ready == null && org.admany.lc2h.worldgen.Determinism.ON) {
                    int height = sampleOrFail((chunkX << 4) + 8, (chunkZ << 4) + 8);
                    return height == SAMPLE_FAILED ? this.heightAccessor.getMinBuildHeight() : height;
                }
                if (ready != null || PlannerHotPath.shouldAvoidBlocking()) {
                    return ready != null ? ready : this.heightAccessor.getMinBuildHeight();
                }
                return existing.join();
            }
            try {
                cached = this.heights.get(key);
                if (cached != null) {
                    HITS.increment();
                    created.complete(cached);
                    return cached;
                }
                int height = sampleOrFail((chunkX << 4) + 8, (chunkZ << 4) + 8);
                if (height == SAMPLE_FAILED) {
                    int fallback = this.heightAccessor.getMinBuildHeight();
                    created.complete(fallback);
                    return fallback;
                }
                this.exactHeights.putIfAbsent(key, height);
                Integer previous = this.heights.putIfAbsent(key, height);
                int result = previous != null ? previous : height;
                if (previous == null) {
                    this.heightOrder.add(key);
                    trimHeightCache();
                }
                created.complete(result);
                return result;
            } catch (RuntimeException | Error failure) {
                created.completeExceptionally(failure);
                throw failure;
            } finally {
                this.heightFlights.remove(key, created);
            }
        }

        public int blockHeight(int blockX, int blockZ) {
            return sample(blockX, blockZ);
        }

        public double erosionAt(int blockX, int blockZ) {
            long key = PackedCoordinateKey.of(blockX, blockZ);
            Double cached = this.erosion.get(key);
            if (cached != null) {
                EROSION_HITS.increment();
                return cached;
            }
            EROSION_SAMPLES.incrementAndGet();
            try {
                double value = this.randomState.router().erosion().compute(
                    new DensityFunction.SinglePointContext(blockX, 0, blockZ));
                Double previous = this.erosion.putIfAbsent(key, value);
                if (previous != null) {
                    return previous;
                }
                this.erosionOrder.add(key);
                trimErosionCache();
                return value;
            } catch (Throwable ignored) {
                EROSION_FAILURES.incrementAndGet();
                return 0.0D;
            }
        }

        private int sample(int blockX, int blockZ) {
            int value = sampleOrFail(blockX, blockZ);
            return value == SAMPLE_FAILED ? this.heightAccessor.getMinBuildHeight() : value;
        }

        private int sampleOrFail(int blockX, int blockZ) {
            SAMPLES.incrementAndGet();
            try {
                return this.generator.getBaseHeight(
                    blockX, blockZ, TYPE, this.heightAccessor, this.randomState);
            } catch (Throwable ignored) {
                FAILURES.incrementAndGet();
                return SAMPLE_FAILED;
            }
        }

        public void publishResidentChunk(ChunkAccess chunk) {
            if (chunk == null || org.admany.lc2h.worldgen.Determinism.ON) {
                return;
            }
            int chunkX = chunk.getPos().x;
            int chunkZ = chunk.getPos().z;
            long key = PackedCoordinateKey.of(chunkX, chunkZ);
            if (this.heights.containsKey(key)) {
                return;
            }
            int height;
            try {
                height = chunk.getHeight(TYPE, 8, 8) + 1;
            } catch (Throwable ignored) {
                return;
            }
            Integer previous = this.heights.putIfAbsent(key, height);
            if (previous == null) {
                RESIDENT_PUBLISHES.incrementAndGet();
                this.heightOrder.add(key);
                trimHeightCache();
            }
        }

        public Integer cachedChunkHeight(int chunkX, int chunkZ) {
            if (org.admany.lc2h.worldgen.Determinism.ON) {
                return chunkHeight(chunkX, chunkZ);
            }
            long key = PackedCoordinateKey.of(chunkX, chunkZ);
            Integer cached = this.heights.get(key);
            if (cached != null) {
                HITS.increment();
            }
            return cached;
        }

        public int exactChunkHeight(int chunkX, int chunkZ) {
            long key = PackedCoordinateKey.of(chunkX, chunkZ);
            Integer cached = exactHeights.get(key);
            if (cached != null) {
                EXACT_SOURCE_REUSES.increment();
                return cached;
            }
            CompletableFuture<Integer> created = new CompletableFuture<>();
            CompletableFuture<Integer> existing = heightFlights.putIfAbsent(key, created);
            if (existing != null) {
                HEIGHT_FLIGHT_WAITS.incrementAndGet();
                try {
                    existing.join();
                } catch (RuntimeException ignored) {
                }
                cached = exactHeights.get(key);
                if (cached != null) {
                    EXACT_SOURCE_REUSES.increment();
                    return cached;
                }
                return sampleOrFail((chunkX << 4) + 8, (chunkZ << 4) + 8);
            }
            try {
                int height = sampleOrFail((chunkX << 4) + 8, (chunkZ << 4) + 8);
                if (height != SAMPLE_FAILED) {
                    publishExactChunkHeight(chunkX, chunkZ, height);
                }
                created.complete(height == SAMPLE_FAILED ? this.heightAccessor.getMinBuildHeight() : height);
                return height;
            } catch (RuntimeException | Error failure) {
                created.completeExceptionally(failure);
                throw failure;
            } finally {
                heightFlights.remove(key, created);
            }
        }

        public static boolean failed(int height) {
            return height == SAMPLE_FAILED;
        }

        public void publishExactChunkHeight(int chunkX, int chunkZ, int height) {
            long key = PackedCoordinateKey.of(chunkX, chunkZ);
            exactHeights.putIfAbsent(key, height);
            if (heights.putIfAbsent(key, height) == null) {
                heightOrder.add(key);
                trimHeightCache();
            }
        }

        private void trimHeightCache() {
            while (this.heights.size() > MAX_CACHED_CHUNKS) {
                Long oldest = this.heightOrder.poll();
                if (oldest == null) {
                    return;
                }
                if (this.heights.remove(oldest) != null) {
                    this.exactHeights.remove(oldest);
                    EVICTIONS.incrementAndGet();
                }
            }
        }

        private void trimErosionCache() {
            while (this.erosion.size() > MAX_CACHED_CHUNKS) {
                Long oldest = this.erosionOrder.poll();
                if (oldest == null) {
                    return;
                }
                this.erosion.remove(oldest);
            }
        }
    }
}
