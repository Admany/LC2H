package org.admany.lc2h.compat.preview;

import net.minecraft.server.level.ServerLevel;
import org.admany.lc2h.compat.DHCompat;
import org.admany.quantified.api.QuantifiedAPI;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class DhStructurePreview {
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("lc2h.dh.structurePreview", "true"));
    private static final Map<ServerLevel, LevelContext> LEVELS = new ConcurrentHashMap<>();
    private static final Map<String, StructurePreviewProvider> PROVIDERS = new ConcurrentHashMap<>();
    private static final ArrayBlockingQueue<Job> QUEUE = new ArrayBlockingQueue<>(128);
    private static final java.util.Set<Key> PENDING = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean DRAINING = new AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicInteger PUBLISHING = new java.util.concurrent.atomic.AtomicInteger();
    private static final AtomicLong EPOCH = new AtomicLong();
    private static final LongAdder REQUESTS = new LongAdder(), BUILDS = new LongAdder(), APPLIED = new LongAdder();
    private static final LongAdder DROPPED = new LongAdder(), FAILURES = new LongAdder(), BUILD_NANOS = new LongAdder();

    private DhStructurePreview() { }

    public static void register(ServerLevel level) {
        if (ENABLED && DHCompat.isLoaded()) LEVELS.computeIfAbsent(level, LevelContext::new);
    }

    public static void onSurface(Object generator, Object source, int minChunkX, int minChunkZ, byte detail) {
        if (!ENABLED || detail < 0 || detail > 6) return;
        try {
            DhPreviewBridge.Surface surface = DhPreviewBridge.surface(generator, source, minChunkX, minChunkZ, detail);
            if (surface == null) return;
            LevelContext level = LEVELS.get(surface.level());
            if (level == null) return;
            REQUESTS.increment();
            level.rememberSurface(surface);
            Key key = new Key(level, surface.position());
            if (!PENDING.add(key)) return;
            Job job = new Job(key, surface, EPOCH.get(), 0, new AtomicBoolean());
            if (!QUEUE.offer(job)) { PENDING.remove(key); DROPPED.increment(); return; }
            drain();
        } catch (RuntimeException | LinkageError failure) { FAILURES.increment(); }
    }

    public static void cityPlanChanged(ServerLevel level, int chunkX, int chunkZ) {
        LevelContext context = LEVELS.get(level);
        if (context == null) return;
        long revision = context.revision.incrementAndGet();
        for (var surface : context.surfaces.values()) {
            if ((chunkX << 4) > surface.maxX() || (chunkX << 4) + 15 < surface.minX()
                || (chunkZ << 4) > surface.maxZ() || (chunkZ << 4) + 15 < surface.minZ()) continue;
            context.surfaceRevisions.merge(surface.position(), revision, Math::max);
            Key key = new Key(context, surface.position());
            if (!PENDING.add(key)) continue;
            if (!QUEUE.offer(new Job(key, surface, EPOCH.get(), 0, new AtomicBoolean()))) {
                PENDING.remove(key); DROPPED.increment();
            }
        }
        drain();
    }

    private static void drain() {
        if (PUBLISHING.get() >= 4) return;
        if (!DRAINING.compareAndSet(false, true)) return;
        Job job = QUEUE.poll();
        if (job == null) { DRAINING.set(false); if (!QUEUE.isEmpty()) drain(); return; }
        long started = System.nanoTime();
        job.revision.set(job.key.level.version(job.key.position));
        try {
            QuantifiedAPI.<Map<Long, PreviewColumn>>compute("lc2h", "dh-structure-preview")
                .threadSafe().allowMainThreadRerouting(false)
                .work(() -> {
                    if (job.epoch != EPOCH.get()) return Map.of();
                    long revision = job.key.level.version(job.key.position);
                    job.revision.set(revision);
                    CachedModel cached = job.key.level.cache.get(job.key.position);
                    if (cached != null && cached.revision == revision) return cached.model;
                    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(150);
                    StructurePreviewProvider.Request request = new StructurePreviewProvider.Request(
                        job.surface.level().getSeed(), job.surface.level().dimension().location().toString(),
                        job.surface.minX(), job.surface.minZ(), job.surface.maxX(), job.surface.maxZ(), deadline);
                    PreviewGeometry geometry = new PreviewGeometry(32768);
                    geometry.merge(job.key.level.city.build(request));
                    for (StructurePreviewProvider provider : PROVIDERS.values()) {
                        if (request.expired()) break;
                        geometry.merge(provider.build(request));
                    }
                    if (job.surface.seeded()) {
                        job.partial.set(request.expired());
                    } else if (!request.expired()) {
                        geometry.merge(job.key.level.structures.build(request));
                        job.partial.set(!job.key.level.structures.complete() || request.expired());
                    } else job.partial.set(true);
                    Map<Long, PreviewColumn> model = geometry.freeze();
                    if (revision != job.key.level.version(job.key.position)) { job.partial.set(true); return Map.of(); }
                    if (job.epoch == EPOCH.get() && !job.partial.get()) job.key.level.remember(job.key.position, model, revision);
                    BUILDS.increment();
                    return model;
                }).submit().whenComplete((model, failure) -> {
                    try {
                    BUILD_NANOS.add(System.nanoTime() - started);
                    if (failure != null) { FAILURES.increment(); job.partial.set(true); finish(job); }
                    else if (job.epoch != EPOCH.get() || model == null || model.isEmpty()) finish(job);
                    else {
                        PUBLISHING.incrementAndGet();
                        try {
                            DhPreviewBridge.publish(job.surface, model, () -> job.epoch == EPOCH.get() && job.revision.get() == job.key.level.version(job.key.position))
                                .whenComplete((count, error) -> {
                                    if (error != null) { FAILURES.increment(); job.partial.set(true); } else APPLIED.add(count);
                                    PUBLISHING.decrementAndGet();
                                    finish(job);
                                });
                        } catch (RuntimeException error) { PUBLISHING.decrementAndGet(); FAILURES.increment(); finish(job); }
                    }
                    } finally { DRAINING.set(false); drain(); }
                });
        } catch (RuntimeException failure) { FAILURES.increment(); finish(job); DRAINING.set(false); drain(); }
    }

    private static void finish(Job job) {
        PENDING.remove(job.key);
        boolean changed = job.revision.get() != job.key.level.version(job.key.position);
        boolean again = job.epoch == EPOCH.get() && (changed || job.partial.get() && job.attempt < 40);
        if (again && PENDING.add(job.key)) {
            CompletableFuture.delayedExecutor(changed ? 1 : 50, TimeUnit.MILLISECONDS).execute(() -> {
                if (job.epoch != EPOCH.get() || !QUEUE.offer(new Job(job.key, job.surface, job.epoch,
                    changed ? 0 : job.attempt + 1, new AtomicBoolean()))) PENDING.remove(job.key);
                drain();
            });
        }
        drain();
    }

    public static void clear() {
        EPOCH.incrementAndGet();
        LEVELS.clear();
        QUEUE.clear();
        PENDING.clear();
    }

    public static String diagnostics() {
        return "structurePreview=" + ENABLED + ", previewLevels=" + LEVELS.size() + ", previewRequests=" + REQUESTS.sum()
            + ", previewBuilds=" + BUILDS.sum() + ", previewColumnsApplied=" + APPLIED.sum()
            + ", previewQueued=" + QUEUE.size() + ", previewDrops=" + DROPPED.sum()
            + ", previewFailures=" + FAILURES.sum() + ", previewBuildMs=" + BUILD_NANOS.sum() / 1_000_000.0
            + ", " + NativeStructurePreview.diagnostics();
    }

    private record Key(LevelContext level, long position) { }
    private record Job(Key key, DhPreviewBridge.Surface surface, long epoch, int attempt, AtomicBoolean partial, AtomicLong revision) {
        Job(Key key, DhPreviewBridge.Surface surface, long epoch, int attempt, AtomicBoolean partial) {
            this(key, surface, epoch, attempt, partial, new AtomicLong(-1));
        }
    }

    private record CachedModel(long revision, Map<Long, PreviewColumn> model) { }
    private static final class LevelContext {
        final CityStructurePreview city;
        final NativeStructurePreview structures;
        final Map<Long, CachedModel> cache = new ConcurrentHashMap<>();
        final AtomicLong revision = new AtomicLong();
        final Map<Long, DhPreviewBridge.Surface> surfaces = new ConcurrentHashMap<>();
        final Map<Long, Long> surfaceRevisions = new ConcurrentHashMap<>();
        long version(long position) { return surfaceRevisions.getOrDefault(position, 0L); }
        final ConcurrentLinkedQueue<Long> surfaceOrder = new ConcurrentLinkedQueue<>();
        void rememberSurface(DhPreviewBridge.Surface surface) {
            if (surfaces.put(surface.position(), surface) == null) surfaceOrder.add(surface.position());
            surfaceRevisions.putIfAbsent(surface.position(), revision.get());
            while (surfaces.size() > 256) {
                Long old = surfaceOrder.poll(); if (old == null) break;
                surfaces.remove(old); surfaceRevisions.remove(old);
            }
        }
        final ConcurrentLinkedQueue<Long> order = new ConcurrentLinkedQueue<>();
        final AtomicLong bytes = new AtomicLong();
        LevelContext(ServerLevel level) { city = new CityStructurePreview(level); structures = new NativeStructurePreview(level); }
        void remember(long position, Map<Long, PreviewColumn> model, long revision) {
            CachedModel stale = cache.remove(position);
            if (stale != null) bytes.addAndGet(-weight(stale.model));
            if (cache.putIfAbsent(position, new CachedModel(revision, model)) == null) {
                order.add(position);
                bytes.addAndGet(weight(model));
            }
            while (bytes.get() > 8L * 1024 * 1024 || cache.size() > 256) {
                Long oldest = order.poll();
                if (oldest == null) break;
                CachedModel removed = cache.remove(oldest);
                if (removed != null) bytes.addAndGet(-weight(removed.model));
            }
        }
        private static long weight(Map<Long, PreviewColumn> model) {
            return 64L + model.values().stream().mapToLong(column -> 104L + 24L * column.spans().size()).sum();
        }
    }
}
